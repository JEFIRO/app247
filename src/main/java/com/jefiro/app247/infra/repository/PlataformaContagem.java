package com.jefiro.app247.infra.repository;

import java.math.BigDecimal;

/** Projeções agregadas por Empresa usadas apenas pelo painel do dono da plataforma. */
public final class PlataformaContagem {
    private PlataformaContagem() {}

    public interface PorEmpresa {
        String getEmpresaId();
        Long getTotal();
    }

    public interface PorCondominio {
        String getCondominioId();
        Long getTotal();
    }

    public interface VendasPorEmpresa {
        String getEmpresaId();
        Long getQuantidade();
        BigDecimal getFaturamento();
    }
}
