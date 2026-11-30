package br.com.tst.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Entity
@Table(name = "nrs")
public class NR {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Integer numero;

    @NotBlank(message = "Informe o nome da NR.")
    @Size(max = 250, message = "O nome deve possuir no máximo 250 caracteres.")
    @Column(nullable = false, length = 250)
    private String nome;

    @Column(name = "validade_meses")
    private Double validadeMeses;

    @Column(name = "dias_aviso")
    private Integer diasAviso = 30;
    public Integer getDiasAviso() { return diasAviso; }
    public void setDiasAviso(Integer v) { diasAviso = v; }

    public NR() {
    }

    public NR(Long id, String nome) {
        this.numero = id.intValue();
        this.nome = nome;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Integer getNumero() { return numero; }
    public void setNumero(Integer numero) { this.numero = numero; }

    public Double getValidadeMeses() {
        return validadeMeses;
    }

    public void setValidadeMeses(Double validadeMeses) {
        this.validadeMeses = validadeMeses;
    }

    public String getNome() {
        return nome;
    }

    public void setNome(String nome) {
        this.nome = nome;
    }
}
