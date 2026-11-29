package br.com.tst.repository;

import br.com.tst.model.NR;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NRRepository extends JpaRepository<NR, Long> {

    boolean existsByNumero(Integer numero);
    boolean existsByNumeroAndIdNot(Integer numero, Long id);

    java.util.Optional<NR> findByNome(String nome);

    boolean existsByNome(String nome);
}
