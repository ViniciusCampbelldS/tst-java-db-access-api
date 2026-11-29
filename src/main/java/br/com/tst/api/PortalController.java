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
 private static final String POSSE="WITH atuais AS (select i.epi_id,d.funcionario_id from entrega_epi_itens i join entregas_epi d on d.id=i.entrega_id where i.encerrado_em is null) ";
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

 @GetMapping("/epis") public List<Map<String,Object>> epis(Authentication a){return jdbc.queryForList(POSSE+"select e.id,e.ca,d.nome,e.vencimento,e.substituido,coalesce(d.dias_aviso,30) as \"diasAviso\" from epis e join atuais f on f.epi_id=e.id left join cas d on d.ca=e.ca where f.funcionario_id=?",Long.valueOf(a.getName()));}
 @GetMapping("/treinamentos") public List<Map<String,Object>> treinamentos(Authentication a){return jdbc.queryForList("select t.id,concat('NR-',lpad(cast(n.numero as varchar(10)),2,'0')) as nr,n.nome,t.data,case when n.validade_meses is null then null else coalesce(p.vencimento,t.data + cast(round(n.validade_meses*30.436875) as integer)) end as vencimento,n.validade_meses as \"validadeMeses\",p.presente,30 as \"diasAviso\" from turmas_treinamento t join nrs n on n.id=t.nr_id join presencas_treinamento p on p.turma_id=t.id where p.funcionario_id=?",Long.valueOf(a.getName()));}
 public record ResumoConformidade(long total,long emDia,long proximos,long vencidos) {}
 public record Conformidade(ResumoConformidade epis,ResumoConformidade treinamentos) {}
 @GetMapping("/conformidade") public Conformidade conformidade() {
  var hoje=java.time.LocalDate.now(java.time.ZoneId.of("America/Sao_Paulo"));
  var epis=jdbc.query("select e.vencimento,coalesce(c.dias_aviso,30) dias from epis e join entrega_epi_itens i on i.epi_id=e.id and i.encerrado_em is null join entregas_epi d on d.id=i.entrega_id join funcionarios f on f.id=d.funcionario_id left join cas c on c.ca=e.ca where f.status in ('At','Af') and e.substituido=false and e.data_descarte is null", (rs,n)->new java.util.AbstractMap.SimpleEntry<>(rs.getObject("vencimento",java.time.LocalDate.class),rs.getInt("dias")));
  var treinos=jdbc.query("select case when n.validade_meses is null then null else coalesce(p.vencimento,t.data + cast(round(n.validade_meses*30.436875) as integer)) end vencimento,30 dias from presencas_treinamento p join turmas_treinamento t on t.id=p.turma_id join nrs n on n.id=t.nr_id join funcionarios f on f.id=p.funcionario_id where p.presente=true and f.status in ('At','Af')", (rs,n)->new java.util.AbstractMap.SimpleEntry<>(rs.getObject("vencimento",java.time.LocalDate.class),rs.getInt("dias")));
  return new Conformidade(resumir(epis,hoje),resumir(treinos,hoje));
 }
 private static ResumoConformidade resumir(List<? extends Map.Entry<java.time.LocalDate,Integer>> itens,java.time.LocalDate hoje){long dia=0,proximos=0,vencidos=0;for(var item:itens){var data=item.getKey();if(data==null||data.isAfter(hoje.plusDays(item.getValue())))dia++;else if(data.isBefore(hoje))vencidos++;else proximos++;}return new ResumoConformidade(itens.size(),dia,proximos,vencidos);}
 public record Relato(@NotNull @Positive Long epiId,@NotBlank @Size(max=100) String situacao,@Size(max=4000)String comentario){}
 @PostMapping("/relatos") @ResponseStatus(HttpStatus.CREATED) public void relato(@Valid @RequestBody Relato r,Authentication a){Long id=Long.valueOf(a.getName());
 Integer owns=jdbc.queryForObject(POSSE+"select count(*) from atuais where epi_id=? and funcionario_id=?",Integer.class,r.epiId(),id);
 if(owns==null||owns==0)throw new ResponseStatusException(HttpStatus.FORBIDDEN);
 jdbc.update("insert into relatos_epi(epi_id,funcionario_id,situacao,comentario,criado_em) values(?,?,?,?,CURRENT_TIMESTAMP)",r.epiId(),id,r.situacao(),r.comentario());
 }
}
