package br.com.tst.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/treinamentos")
public class TreinamentoApiController {
    private final JdbcTemplate jdbc;
    private final br.com.tst.service.HistoricoService historico;

    public TreinamentoApiController(JdbcTemplate jdbc, br.com.tst.service.HistoricoService historico) {
        this.jdbc = jdbc;
        this.historico = historico;
    }

    private static final java.util.Set<String> TIPOS_DOCUMENTO = java.util.Set.of("application/pdf", "image/png", "image/jpeg");

    public record TurmaRequest(@NotNull @Positive Long nrId, @NotNull LocalDate data,
                               @NotNull LocalTime horario, @NotEmpty @Size(max = 100) List<@Positive Long> funcionarioIds) {}
    public record EditarTurmaRequest(@NotNull @Positive Long nrId, @NotNull LocalDate data, @NotNull LocalTime horario) {}
    public record PresencaRequest(@NotNull Boolean presente) {}
    public record ParticipanteRequest(@NotNull @Positive Long funcionarioId, @NotNull Boolean presente) {}
    public record ParticipantesRequest(@NotNull @Size(max=100) List<@NotNull @Valid ParticipanteRequest> participantes, @NotNull @Size(max=100) List<@NotNull @Valid ParticipanteRequest> original, @Valid EditarTurmaRequest turma, @Valid EditarTurmaRequest originalTurma) {}
    private static Map<String,Object> documentoSnap(String nome, String tipo, int tamanho) {
        var m = new java.util.LinkedHashMap<String,Object>();
        m.put("documentoNome", nome); m.put("tipo", tipo); m.put("tamanhoBytes", tamanho);
        return m;
    }

    private Map<String,Object> documentoAtual(long turmaId) {
        var rows = jdbc.queryForList("select documento_nome,documento_tipo_conteudo,length(documento_conteudo) as tamanho from turmas_treinamento where id=? for update", turmaId);
        if (rows.isEmpty()) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND, "Turma não encontrada.");
        var r = rows.getFirst();
        return r.get("documento_nome") == null ? null : documentoSnap((String) r.get("documento_nome"), (String) r.get("documento_tipo_conteudo"), ((Number) r.get("tamanho")).intValue());
    }

    /** Envia ou substitui o documento da turma (PDF, PNG ou JPEG de até 5 MB). */
    @PutMapping("/turmas/{turmaId}/documento")
    @org.springframework.transaction.annotation.Transactional
    public Map<String,Object> enviarDocumento(@PathVariable long turmaId, @RequestParam("arquivo") org.springframework.web.multipart.MultipartFile arquivo) throws java.io.IOException {
        var tipo = arquivo.getContentType();
        if (arquivo.isEmpty() || tipo == null || !TIPOS_DOCUMENTO.contains(tipo)) throw new IllegalArgumentException("Envie um documento PDF, PNG ou JPEG.");
        if (arquivo.getSize() > 5L * 1024 * 1024) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "O documento deve ter até 5 MB.");
        var antes = documentoAtual(turmaId);
        var conteudo = arquivo.getBytes();
        var nome = arquivo.getOriginalFilename() == null || arquivo.getOriginalFilename().isBlank() ? "documento" : arquivo.getOriginalFilename().replaceAll("[\\\\/]", "_");
        if (nome.length() > 255) nome = nome.substring(0, 255);
        jdbc.update("update turmas_treinamento set documento_nome=?,documento_tipo_conteudo=?,documento_conteudo=? where id=?", nome, tipo, conteudo, turmaId);
        var depois = documentoSnap(nome, tipo, conteudo.length);
        historico.registrar("TURMA", turmaId, antes == null ? "DOCUMENTO_ENVIO" : "DOCUMENTO_ALTERACAO", antes, depois);
        return depois;
    }

    @GetMapping("/turmas/{turmaId}/documento")
    public org.springframework.http.ResponseEntity<byte[]> baixarDocumento(@PathVariable long turmaId) {
        var rows = jdbc.queryForList("select documento_nome,documento_tipo_conteudo,documento_conteudo from turmas_treinamento where id=? and documento_conteudo is not null", turmaId);
        if (rows.isEmpty()) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND, "Documento não encontrado.");
        var r = rows.getFirst();
        return org.springframework.http.ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.parseMediaType((String) r.get("documento_tipo_conteudo")))
                .header("Content-Disposition", org.springframework.http.ContentDisposition.attachment().filename((String) r.get("documento_nome"), java.nio.charset.StandardCharsets.UTF_8).build().toString())
                .body((byte[]) r.get("documento_conteudo"));
    }

    @DeleteMapping("/turmas/{turmaId}/documento")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @org.springframework.transaction.annotation.Transactional
    public void apagarDocumento(@PathVariable long turmaId) {
        var antes = documentoAtual(turmaId);
        if (antes == null) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND, "Documento não encontrado.");
        jdbc.update("update turmas_treinamento set documento_nome=null,documento_tipo_conteudo=null,documento_conteudo=null where id=?", turmaId);
        historico.registrar("TURMA", turmaId, "DOCUMENTO_EXCLUSAO", antes, null);
    }
    private Map<String,Object> presencaSnap(Map<String,Object> r, long funcionarioId) {
        var m = new java.util.LinkedHashMap<String,Object>();
        m.put("_funcionarioId", funcionarioId);
        m.put("_funcionarioNome", jdbc.queryForObject("select nome from funcionarios where id=?", String.class, funcionarioId));
        m.put("presente", r.get("presente"));
        m.put("concluidoEm", r.get("concluido_em") == null ? null : r.get("concluido_em").toString());
        m.put("vencimento", r.get("vencimento") == null ? null : r.get("vencimento").toString());
        return m;
    }

    @GetMapping("/turmas")
    public List<Map<String,Object>> turmas() {
        return jdbc.queryForList("select t.id,t.nr_id as \"nrId\",n.validade_meses as \"validadeMeses\",n.numero as \"nrNumero\",n.nome as \"nrNome\",t.data,t.horario,t.documento_nome as \"documentoNome\",p.funcionario_id as \"funcionarioId\",f.nome as funcionario,p.presente,case when p.presente=true and n.validade_meses is not null then cast(t.data + n.validade_meses * interval '1 month' as date) else null end as vencimento from turmas_treinamento t join nrs n on n.id=t.nr_id left join presencas_treinamento p on p.turma_id=t.id left join funcionarios f on f.id=p.funcionario_id order by t.data desc,t.id desc");
    }

    @PostMapping("/turmas")
    @ResponseStatus(HttpStatus.CREATED)
    @org.springframework.transaction.annotation.Transactional
    public Map<String,Object> criarTurma(@Valid @RequestBody TurmaRequest request) {
        var ids=request.funcionarioIds().stream().distinct().sorted().toList();
        if(ids.size()!=request.funcionarioIds().size()) throw new IllegalArgumentException("Funcionários repetidos na turma.");
        for(var id:ids) if(jdbc.queryForObject("select count(*) from funcionarios where id=? and status <> 'In'",Integer.class,id)==0) throw new IllegalArgumentException("Funcionário inexistente ou inativo.");
        if (jdbc.queryForObject("select count(*) from nrs where id=?", Integer.class, request.nrId()) == 0) {
            throw new IllegalArgumentException("NR não cadastrada.");
        }
        var turma=jdbc.queryForMap("insert into turmas_treinamento(nr_id,data,horario) values(?,?,?) returning id,nr_id as \"nrId\",data,horario",request.nrId(),request.data(),request.horario());
        long turmaId=((Number)turma.get("id")).longValue();
        for(var id:ids) jdbc.update("insert into presencas_treinamento(turma_id,funcionario_id,presente) values(?,?,false)",turmaId,id);
        historico.registrar("TURMA", turmaId, "CRIACAO", null, Map.of("nrId", request.nrId(), "data", request.data().toString(), "horario", request.horario().toString(), "funcionarioIds", ids));
        return turma;
    }

    @PutMapping("/turmas/{turmaId}/participantes")
    @org.springframework.transaction.annotation.Transactional
    public void salvarParticipantes(@PathVariable long turmaId, @Valid @RequestBody ParticipantesRequest request) {
        var turmas = jdbc.queryForList("select nr_id,data,horario from turmas_treinamento where id=? for update", turmaId);
        if (turmas.isEmpty()) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND, "Turma não encontrada.");
        if ((request.turma()==null) != (request.originalTurma()==null)) throw new IllegalArgumentException("Informe os dados originais da turma.");
        if (request.turma()!=null) {
            var t=turmas.getFirst(); var original=request.originalTurma(); var atual=request.turma();
            if (((Number)t.get("nr_id")).longValue()!=original.nrId() || !LocalDate.parse(t.get("data").toString()).equals(original.data()) || !LocalTime.parse(t.get("horario").toString()).equals(original.horario())) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.CONFLICT,"A turma foi alterada por outra pessoa. Recarregue antes de salvar.");
            if (jdbc.queryForObject("select count(*) from nrs where id=?",Integer.class,atual.nrId())==0) throw new IllegalArgumentException("NR não cadastrada.");
            if (!atual.equals(original)) {
                jdbc.update("update turmas_treinamento set nr_id=?,data=?,horario=? where id=?",atual.nrId(),atual.data(),atual.horario(),turmaId);
                if (!atual.nrId().equals(original.nrId()) || !atual.data().equals(original.data())) jdbc.update("update presencas_treinamento set vencimento=cast(?::date + (select validade_meses * interval '1 month' from nrs where id=?) as date) where turma_id=? and presente=true",atual.data(),atual.nrId(),turmaId);
                historico.registrar("TURMA",turmaId,"EDICAO",Map.of("nrId",original.nrId(),"data",original.data().toString(),"horario",original.horario().toString()),Map.of("nrId",atual.nrId(),"data",atual.data().toString(),"horario",atual.horario().toString()));
            }
        }
        var atuais = jdbc.queryForList("select funcionario_id,presente,concluido_em,vencimento from presencas_treinamento where turma_id=? order by funcionario_id for update",turmaId);
        var antes = new java.util.LinkedHashMap<Long,Boolean>();
        for (var row : atuais) antes.put(((Number)row.get("funcionario_id")).longValue(), Boolean.TRUE.equals(row.get("presente")));
        var esperado = new java.util.LinkedHashMap<Long,Boolean>();
        for (var p : request.original()) if (esperado.put(p.funcionarioId(),p.presente()) != null) throw new IllegalArgumentException("Funcionário repetido.");
        if (!antes.equals(esperado)) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.CONFLICT,"A turma foi alterada por outra pessoa. Recarregue antes de salvar.");
        var novo = new java.util.LinkedHashMap<Long,Boolean>();
        for (var p : request.participantes()) {
            if (novo.put(p.funcionarioId(),p.presente()) != null) throw new IllegalArgumentException("Funcionário repetido.");
            if (!antes.containsKey(p.funcionarioId()) && jdbc.queryForObject("select count(*) from funcionarios where id=? and status <> 'In'",Integer.class,p.funcionarioId()) == 0) throw new IllegalArgumentException("Funcionário inexistente ou inativo.");
        }
        for (var row : atuais) {
            long id=((Number)row.get("funcionario_id")).longValue();
            if (!novo.containsKey(id)) {
                historico.registrar("TURMA",turmaId,"PARTICIPANTE_EXCLUSAO",presencaSnap(row,id),null);
                jdbc.update("delete from presencas_treinamento where turma_id=? and funcionario_id=?",turmaId,id);
            }
        }
        for (var item : novo.entrySet()) {
            long id=item.getKey(); boolean presente=item.getValue();
            if (!antes.containsKey(id)) {
                jdbc.update("insert into presencas_treinamento(turma_id,funcionario_id,presente) values(?,?,false)",turmaId,id);
                historico.registrar("TURMA",turmaId,"PARTICIPANTE_INCLUSAO",null,presencaSnap(jdbc.queryForMap("select presente,concluido_em,vencimento from presencas_treinamento where turma_id=? and funcionario_id=?",turmaId,id),id));
            }
            if (presente != antes.getOrDefault(id,false)) {
                var estadoSql="select presente,concluido_em,vencimento from presencas_treinamento where turma_id=? and funcionario_id=?";
                var anterior=jdbc.queryForMap(estadoSql,turmaId,id);
                jdbc.update("update presencas_treinamento set presente=?,concluido_em=case when ? then current_date else null end,vencimento=case when ? then (select cast(t.data + n.validade_meses * interval '1 month' as date) from nrs n join turmas_treinamento t on t.nr_id=n.id where t.id=?) else null end where turma_id=? and funcionario_id=?",presente,presente,presente,turmaId,turmaId,id);
                historico.registrar("TURMA",turmaId,"PRESENCA",presencaSnap(anterior,id),presencaSnap(jdbc.queryForMap(estadoSql,turmaId,id),id));
            }
        }
    }

    @PatchMapping("/turmas/{turmaId}/participantes/{funcionarioId}")
    @org.springframework.transaction.annotation.Transactional
    public void presenca(@PathVariable long turmaId,@PathVariable long funcionarioId,@Valid @RequestBody PresencaRequest request,Authentication sessao) {
        if (jdbc.queryForList("select id from turmas_treinamento where id=? for update", turmaId).isEmpty()) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND);
        var estadoSql="select presente,concluido_em,vencimento from presencas_treinamento where turma_id=? and funcionario_id=?";
        var antes=jdbc.queryForList(estadoSql+" for update",turmaId,funcionarioId);
        if(antes.isEmpty()) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND);
        jdbc.update("""
            update presencas_treinamento set presente=?,
            concluido_em=case when ? then current_date else null end,
            vencimento=case when ? then (select cast(t.data + n.validade_meses * interval '1 month' as date) from nrs n join turmas_treinamento t on t.nr_id=n.id where t.id=?) else null end
            where turma_id=? and funcionario_id=?
            """,request.presente(),request.presente(),request.presente(),turmaId,turmaId,funcionarioId);
        historico.registrar("TURMA", turmaId, "PRESENCA", presencaSnap(antes.getFirst(), funcionarioId), presencaSnap(jdbc.queryForMap(estadoSql,turmaId,funcionarioId), funcionarioId));
    }

    @PutMapping("/turmas/{turmaId}")
    @org.springframework.transaction.annotation.Transactional
    public Map<String, Object> editarTurma(@PathVariable long turmaId, @Valid @RequestBody EditarTurmaRequest request) {
        var turmas = jdbc.queryForList("select nr_id,data,horario from turmas_treinamento where id=? for update", turmaId);
        if (turmas.isEmpty()) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND, "Turma não encontrada.");
        if (jdbc.queryForObject("select count(*) from presencas_treinamento where turma_id=? and presente=true", Integer.class, turmaId) > 0) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.CONFLICT, "Uma turma com presença registrada não pode ser editada.");
        }
        if (jdbc.queryForObject("select count(*) from nrs where id=?", Integer.class, request.nrId()) == 0) throw new IllegalArgumentException("NR não cadastrada.");
        var original = turmas.getFirst();
        var antes = Map.of("nrId", ((Number) original.get("nr_id")).longValue(), "data", original.get("data").toString(), "horario", LocalTime.parse(original.get("horario").toString()).toString());
        var depois = Map.of("nrId", request.nrId(), "data", request.data().toString(), "horario", request.horario().toString());
        jdbc.update("update turmas_treinamento set nr_id=?,data=?,horario=? where id=?", request.nrId(), request.data(), request.horario(), turmaId);
        historico.registrar("TURMA", turmaId, "EDICAO", antes, depois);
        return Map.of("id", turmaId, "nrId", request.nrId(), "data", request.data(), "horario", request.horario());
    }
}
