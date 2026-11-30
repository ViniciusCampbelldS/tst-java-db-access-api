package br.com.tst.dto;

import br.com.tst.model.NR;

public record NRResponse(Long id, Integer numero, String nome, Double validadeMeses, Integer diasAviso) {

    public static NRResponse from(NR nr) {
        return new NRResponse(nr.getId(), nr.getNumero(), nr.getNome(), nr.getValidadeMeses(), nr.getDiasAviso());
    }
}
