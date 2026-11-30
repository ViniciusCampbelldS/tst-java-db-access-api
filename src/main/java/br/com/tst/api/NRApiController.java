package br.com.tst.api;

import br.com.tst.dto.NRRequest;
import br.com.tst.dto.NRResponse;
import br.com.tst.model.NR;
import br.com.tst.repository.NRRepository;
import br.com.tst.service.HistoricoService;
import br.com.tst.service.RegistroNaoEncontradoException;
import org.springframework.transaction.annotation.Transactional;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/nrs")
public class NRApiController {

    private final NRRepository nrRepository;
    private final HistoricoService historico;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    public NRApiController(NRRepository nrRepository, HistoricoService historico, org.springframework.jdbc.core.JdbcTemplate jdbc) {
        this.nrRepository = nrRepository;
        this.historico = historico;
        this.jdbc = jdbc;
    }

    @GetMapping
    public List<NRResponse> listar() {
        return nrRepository.findAll().stream()
                .map(NRResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    public NRResponse buscar(@PathVariable Long id) {
        return NRResponse.from(buscarNr(id));
    }

    @PostMapping
    @Transactional
    public ResponseEntity<NRResponse> cadastrar(@Valid @RequestBody NRRequest request) {
        var novo = new NR(request.numero().longValue(), request.nome().trim());
        novo.setValidadeMeses(request.validadeMeses()); novo.setDiasAviso(request.diasAviso() == null ? 30 : request.diasAviso());
        NR nr = nrRepository.save(novo);
        historico.registrar("NR", nr.getId(), "CRIACAO", null, snap(nr));
        return ResponseEntity.created(URI.create("/nrs/" + nr.getId()))
                .body(NRResponse.from(nr));
    }

    @PutMapping("/{id}")
    @Transactional
    public NRResponse atualizar(
            @PathVariable Long id,
            @Valid @RequestBody NRRequest request
    ) {
        NR nr = buscarNr(id);
        var antes = snap(nr);
        nr.setNumero(request.numero()); nr.setNome(request.nome().trim()); nr.setValidadeMeses(request.validadeMeses()); if(request.diasAviso()!=null) nr.setDiasAviso(request.diasAviso());
        var salvo = nrRepository.save(nr);
        historico.registrar("NR", salvo.getId(), "EDICAO", antes, snap(salvo));
        return NRResponse.from(salvo);
    }

    public record VinculosRequest(@jakarta.validation.constraints.NotNull List<@jakarta.validation.constraints.Positive Long> funcionarios, @jakarta.validation.constraints.NotNull List<@jakarta.validation.constraints.Positive Long> original) {}

    @GetMapping("/{id}/funcionarios")
    public List<Long> funcionarios(@PathVariable Long id) {
        buscarNr(id);
        return jdbc.queryForList("select funcionario_id from funcionarios_nrs where nr_id=? order by funcionario_id", Long.class, id);
    }

    @PutMapping("/{id}/funcionarios")
    @Transactional
    public void salvarFuncionarios(@PathVariable Long id, @Valid @RequestBody VinculosRequest request) {
        if (jdbc.queryForList("select id from nrs where id=? for update", Long.class, id).isEmpty()) throw new RegistroNaoEncontradoException("NR não encontrada: " + id);
        var atuais = new java.util.TreeSet<>(funcionarios(id));
        var original = new java.util.TreeSet<>(request.original());
        var desejados = new java.util.TreeSet<>(request.funcionarios());
        if (originalInvalid(request.original(), original) || originalInvalid(request.funcionarios(), desejados)) throw new IllegalArgumentException("Funcionário repetido.");
        if (!atuais.equals(original)) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.CONFLICT, "Os vínculos foram alterados. Recarregue antes de salvar.");
        for (Long f : desejados) if (!atuais.contains(f)) {
            if (jdbc.queryForObject("select count(*) from funcionarios where id=? and status in ('At','Af')", Integer.class, f)==0) throw new IllegalArgumentException("Funcionário inexistente ou inativo.");
            jdbc.update("insert into funcionarios_nrs(funcionario_id,nr_id) values(?,?)", f, id);
        }
        for (Long f : atuais) if (!desejados.contains(f)) jdbc.update("delete from funcionarios_nrs where nr_id=? and funcionario_id=?",id,f);
        if (!atuais.equals(desejados)) historico.registrar("NR",id,"EDICAO_FUNCIONARIOS",Map.of("funcionarioIds",atuais),Map.of("funcionarioIds",desejados));
    }
    private static boolean originalInvalid(List<Long> ids, java.util.Set<Long> unicos) { return ids.size()!=unicos.size(); }
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void excluir(@PathVariable Long id) {
        NR nr = buscarNr(id);
        var antes = snap(nr);
        nrRepository.delete(nr);
        historico.registrar("NR", id, "EXCLUSAO", antes, null);
    }

    private static Map<String, Object> snap(NR nr) {
        var m = new java.util.LinkedHashMap<String, Object>();
        m.put("numero", nr.getNumero());
        m.put("nome", nr.getNome());
        m.put("validadeMeses", nr.getValidadeMeses()); m.put("diasAviso", nr.getDiasAviso());
        return m;
    }

    private NR buscarNr(Long id) {
        return nrRepository.findById(id)
                .orElseThrow(() -> new RegistroNaoEncontradoException(
                        "NR não encontrada: " + id
                ));
    }
}
