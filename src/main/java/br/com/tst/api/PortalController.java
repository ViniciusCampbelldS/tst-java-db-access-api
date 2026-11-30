package br.com.tst.api;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.Authentication;
import org.springframework.jdbc.core.JdbcTemplate;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
@RestController @RequestMapping("/portal")
public class PortalController {
 private static final String POSSE="WITH atuais AS (select i.epi_id,d.funcionario_id,d.data_entrega from entrega_epi_itens i join entregas_epi d on d.id=i.entrega_id where i.encerrado_em is null) ";
 private final JdbcTemplate jdbc;
 private final br.com.tst.service.HistoricoService historico;
 public PortalController(JdbcTemplate j, br.com.tst.service.HistoricoService historico){this.jdbc=j;this.historico=historico;}
 public record EventoPessoal(java.time.Instant criadoEm, String acao, Object antes, Object depois) {}
 public record PaginaPessoal(List<EventoPessoal> itens, long total, int pagina, int tamanho) {}
 @GetMapping("/historico") public PaginaPessoal historico(Authentication a, @RequestParam(defaultValue="0") int pagina, @RequestParam(defaultValue="20") int tamanho) {
  var resultado = historico.listar("FUNCIONARIO", Long.valueOf(a.getName()), null, null, null, pagina, tamanho);
  var itens = resultado.itens().stream().map(e -> new EventoPessoal(e.criadoEm(), e.acao(), e.antes(), e.depois())).toList();
  return new PaginaPessoal(itens, resultado.total(), resultado.pagina(), resultado.tamanho());
 }

 @GetMapping("/epis") public List<Map<String,Object>> epis(Authentication a){return jdbc.queryForList(POSSE+"select e.id,e.ca,d.nome,e.vencimento,f.data_entrega as \"dataEntrega\",e.substituido,coalesce(d.dias_aviso,30) as \"diasAviso\" from epis e join atuais f on f.epi_id=e.id left join cas d on d.ca=e.ca where f.funcionario_id=?",Long.valueOf(a.getName()));}
 @GetMapping("/treinamentos") public List<Map<String,Object>> treinamentos(Authentication a){return jdbc.queryForList("select t.id,concat('NR-',lpad(cast(n.numero as varchar(10)),2,'0')) as nr,n.nome,t.data,case when not p.presente or n.validade_meses is null then null else cast(t.data + n.validade_meses * interval '1 month' as date) end as vencimento,n.validade_meses as \"validadeMeses\",p.presente,coalesce(n.dias_aviso,30) as \"diasAviso\" from turmas_treinamento t join nrs n on n.id=t.nr_id join presencas_treinamento p on p.turma_id=t.id where p.funcionario_id=?",Long.valueOf(a.getName()));}
 public record ResumoConformidade(long total,long emDia,long proximos,long vencidos) {}
 @GetMapping("/meus-treinamentos")
 public List<Map<String,Object>> meusTreinamentos(Authentication auth) {
  return jdbc.queryForList("""
      with funcionario as (select cast(? as bigint) as id),
      participacoes as (
        select t.id, t.nr_id, t.data, p.presente and t.data <= current_date as presente
          from presencas_treinamento p
          join turmas_treinamento t on t.id = p.turma_id
          join funcionario f on p.funcionario_id = f.id
      ),
      exigidas as (
        select fn.nr_id from funcionarios_nrs fn join funcionario f on fn.funcionario_id = f.id
      ),
      visiveis as (select nr_id from exigidas union select nr_id from participacoes)
      select turma.id, n.id as "nrId", concat('NR-', case when n.numero < 10 then '0' else '' end, n.numero) as nr,
             n.nome, turma.data,
             case when turma.presente then cast(turma.data + n.validade_meses * interval '1 month' as date)
                  else null end as vencimento,
             n.validade_meses as "validadeMeses", coalesce(turma.presente, false) as presente,
             coalesce(n.dias_aviso, 30) as "diasAviso",
             exists (select 1 from exigidas e where e.nr_id = n.id) as exigida
        from visiveis v
        join nrs n on n.id = v.nr_id
        left join participacoes turma on turma.nr_id = n.id
       order by n.nome, n.id, turma.data desc, turma.id desc
      """, Long.valueOf(auth.getName()));
 }
 public record Conformidade(ResumoConformidade epis,ResumoConformidade treinamentos) {}
 @GetMapping("/conformidade") public Conformidade conformidade() {
  var hoje=java.time.LocalDate.now(java.time.ZoneId.of("America/Sao_Paulo"));
  var epis=jdbc.query("select e.vencimento,coalesce(c.dias_aviso,30) dias from epis e join entrega_epi_itens i on i.epi_id=e.id and i.encerrado_em is null join entregas_epi d on d.id=i.entrega_id join funcionarios f on f.id=d.funcionario_id left join cas c on c.ca=e.ca where f.status in ('At','Af') and e.substituido=false and e.data_descarte is null", (rs,n)->new java.util.AbstractMap.SimpleEntry<>(rs.getObject("vencimento",java.time.LocalDate.class),rs.getInt("dias")));
  var obrigatorios=situacoesTreinamento(null,hoje);
  long vencidos=obrigatorios.stream().filter(t->t.situacao().equals("vencido")).count();
  long proximos=obrigatorios.stream().filter(t->t.situacao().equals("proximo")).count();
  return new Conformidade(resumir(epis,hoje),new ResumoConformidade(obrigatorios.size(),obrigatorios.size()-vencidos-proximos,proximos,vencidos));
 }
 public record SituacaoTreinamento(long funcionarioId,String funcionario,long nrId,long numero,String nome,java.time.LocalDate data,java.time.LocalDate vencimento,String situacao,Long dias) {}
 @GetMapping("/situacoes-treinamentos") public List<SituacaoTreinamento> situacoes(Authentication a, @RequestParam(defaultValue="false") boolean todos) {
  boolean autorizado=a.getAuthorities().stream().anyMatch(r->java.util.Set.of("ROLE_ADM","ROLE_tst","ROLE_rh","ROLE_gerencia").contains(r.getAuthority()));
  if(todos&&!autorizado) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  return situacoesTreinamento(todos?null:Long.valueOf(a.getName()),java.time.LocalDate.now(java.time.ZoneId.of("America/Sao_Paulo")));
 }
 private List<SituacaoTreinamento> situacoesTreinamento(Long funcionarioId,java.time.LocalDate hoje) {
  String sql="""
    with pares as (
      select fn.funcionario_id,fn.nr_id from funcionarios_nrs fn
      union
      select p.funcionario_id,t.nr_id from presencas_treinamento p join turmas_treinamento t on t.id=p.turma_id where p.presente=true and t.data<=?
    ), concluidos as (
      select p.funcionario_id,t.nr_id,t.data,row_number() over(partition by p.funcionario_id,t.nr_id order by t.data desc,t.id desc) ordem
      from presencas_treinamento p join turmas_treinamento t on t.id=p.turma_id where p.presente=true and t.data<=?
    )
    select f.id funcionario_id,f.nome funcionario,n.id nr_id,n.numero,n.nome,coalesce(n.dias_aviso,30) dias_aviso,c.data,cast(c.data + n.validade_meses * interval '1 month' as date) vencimento
    from pares x join funcionarios f on f.id=x.funcionario_id join nrs n on n.id=x.nr_id
    left join concluidos c on c.funcionario_id=x.funcionario_id and c.nr_id=x.nr_id and c.ordem=1
    where f.status in ('At','Af') and (cast(? as bigint) is null or f.id=?) order by f.nome,n.numero,n.nome
    """;
  return jdbc.query(sql,(rs,i)->{
   var data=rs.getObject("data",java.time.LocalDate.class);
   var vencimento=rs.getObject("vencimento",java.time.LocalDate.class);
   Long dias=vencimento==null?null:java.time.temporal.ChronoUnit.DAYS.between(hoje,vencimento);
   String situacao=data==null||dias!=null&&dias<0?"vencido":dias!=null&&dias<=rs.getInt("dias_aviso")?"proximo":"em_dia";
   return new SituacaoTreinamento(rs.getLong("funcionario_id"),rs.getString("funcionario"),rs.getLong("nr_id"),rs.getLong("numero"),rs.getString("nome"),data,vencimento,situacao,dias);
  },hoje,hoje,funcionarioId,funcionarioId);
 }
 private static ResumoConformidade resumir(List<? extends Map.Entry<java.time.LocalDate,Integer>> itens,java.time.LocalDate hoje){long dia=0,proximos=0,vencidos=0;for(var item:itens){var data=item.getKey();if(data==null||data.isAfter(hoje.plusDays(item.getValue())))dia++;else if(data.isBefore(hoje))vencidos++;else proximos++;}return new ResumoConformidade(itens.size(),dia,proximos,vencidos);}
 public record Relato(@NotNull @Positive Long epiId,@NotBlank @Size(max=100) String situacao,@Size(max=4000)String comentario){}
 @PostMapping("/relatos") @ResponseStatus(HttpStatus.CREATED) public void relato(@Valid @RequestBody Relato r,Authentication a){Long id=Long.valueOf(a.getName());
 Integer owns=jdbc.queryForObject(POSSE+"select count(*) from atuais where epi_id=? and funcionario_id=?",Integer.class,r.epiId(),id);
 if(owns==null||owns==0)throw new ResponseStatusException(HttpStatus.FORBIDDEN);
 jdbc.update("insert into relatos_epi(epi_id,funcionario_id,situacao,comentario,criado_em) values(?,?,?,?,CURRENT_TIMESTAMP)",r.epiId(),id,r.situacao(),r.comentario());
 }
}
