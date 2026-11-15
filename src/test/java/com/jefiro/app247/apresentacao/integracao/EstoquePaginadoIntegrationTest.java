package com.jefiro.app247.apresentacao.integracao;

import com.jefiro.app247.domain.model.Condominio;
import com.jefiro.app247.domain.model.Empresa;
import com.jefiro.app247.domain.model.Produto;
import com.jefiro.app247.domain.model.auth.RoleUser;
import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.domain.model.enum_type.UnidadeMedida;
import com.jefiro.app247.infra.repository.CategoriaProdutoRepository;
import com.jefiro.app247.infra.repository.CondominioRepository;
import com.jefiro.app247.infra.repository.ProdutoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Histórico de movimentações e saldo do mercado em páginas: só quando o cliente envia
 * {@code page}; sem ele, a resposta continua sendo a lista inteira de antes.
 */
class EstoquePaginadoIntegrationTest extends IntegracaoBase {

    @Autowired ProdutoRepository produtos;
    @Autowired CategoriaProdutoRepository categorias;
    @Autowired CondominioRepository condominios;

    private User admin;
    private Condominio condominio;
    private Produto agua;
    private Produto biscoito;
    private Produto cafe;

    @BeforeEach
    void cenario() {
        Empresa empresa = novaEmpresa();
        admin = novoUsuario(empresa, "39053344705", RoleUser.ADMIN);
        Condominio c = new Condominio();
        c.setNome("Residencial Firenze");
        c.setEmpresa(empresa);
        c.setAtivo(true);
        condominio = condominios.saveAndFlush(c);
        // Sem acento na inicial: o H2 dos testes ordena por byte ("Á" depois de "Z"),
        // diferente da collation do MySQL; a ordem conferida aqui não depende disso.
        agua = produto(empresa, "AGUA-01", "Agua Mineral 500ml");
        biscoito = produto(empresa, "BISC-01", "Biscoito Recheado");
        cafe = produto(empresa, "CAFE-01", "Café Torrado 250g");
    }

    @Test
    @DisplayName("Sem page, o histórico central continua vindo inteiro como lista")
    void historicoCentralSemPaginaContinuaLista() throws Exception {
        central(agua, "entrada", "10");
        central(agua, "saida", "2");

        mvc.perform(get("/estoque-empresa/movimentacoes").header("Authorization", bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    @DisplayName("Histórico central em páginas, do mais recente, com filtro por tipo e por produto")
    void historicoCentralPaginado() throws Exception {
        central(agua, "entrada", "10");
        central(agua, "entrada", "5");
        central(agua, "saida", "2");
        central(biscoito, "entrada", "7");

        mvc.perform(get("/estoque-empresa/movimentacoes").param("page", "0").param("size", "3")
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(3))
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content[0].produtoId").value(biscoito.getIdProduto()));

        mvc.perform(get("/estoque-empresa/movimentacoes").param("page", "0").param("tipo", "SAIDA")
                        .header("Authorization", bearer(admin)))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].tipo").value("SAIDA"));

        mvc.perform(get("/estoque-empresa/movimentacoes").param("page", "0")
                        .param("tipo", "ENTRADA,SAIDA").param("produtoId", agua.getIdProduto())
                        .header("Authorization", bearer(admin)))
                .andExpect(jsonPath("$.totalElements").value(3));
    }

    @Test
    @DisplayName("Saldo do mercado em páginas por nome, com busca por nome ou SKU no servidor")
    void saldoDoMercadoPaginado() throws Exception {
        for (Produto p : new Produto[]{cafe, agua, biscoito}) disponibilizar(p, "4");

        mvc.perform(get("/condominios/{id}/estoque", condominio.getIdCondominio())
                        .header("Authorization", bearer(admin)))
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(3));

        mvc.perform(get("/condominios/{id}/estoque", condominio.getIdCondominio())
                        .param("page", "0").param("size", "2").header("Authorization", bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[*].produto", contains("Agua Mineral 500ml", "Biscoito Recheado")));

        mvc.perform(get("/condominios/{id}/estoque", condominio.getIdCondominio())
                        .param("page", "0").param("busca", "café").header("Authorization", bearer(admin)))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].produtoId").value(cafe.getIdProduto()));

        mvc.perform(get("/condominios/{id}/estoque", condominio.getIdCondominio())
                        .param("page", "0").param("busca", "bisc-0").header("Authorization", bearer(admin)))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].produtoId").value(biscoito.getIdProduto()));
    }

    @Test
    @DisplayName("Histórico do mercado em páginas, com filtro por tipo")
    void historicoDoMercadoPaginado() throws Exception {
        disponibilizar(agua, "10");
        disponibilizar(biscoito, "3");
        mvc.perform(put("/condominios/{c}/estoque/{p}", condominio.getIdCondominio(), agua.getIdProduto())
                        .header("Authorization", bearer(admin)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantidade\":8,\"motivo\":\"Contagem\"}"))
                .andExpect(status().isOk());

        mvc.perform(get("/condominios/{id}/estoque/movimentacoes", condominio.getIdCondominio())
                        .param("page", "0").param("size", "2").header("Authorization", bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].tipo").value("AJUSTE"));

        mvc.perform(get("/condominios/{id}/estoque/movimentacoes", condominio.getIdCondominio())
                        .param("page", "0").param("tipo", "AJUSTE").header("Authorization", bearer(admin)))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].produtoId").value(agua.getIdProduto()));
    }

    private Produto produto(Empresa empresa, String sku, String nome) {
        Produto p = new Produto();
        p.setEmpresa(empresa);
        p.setCodigoInterno(sku);
        p.setNome(nome);
        p.setPreco(new BigDecimal("5.00"));
        p.setCategoria(com.jefiro.app247.CategoriaTeste.de(categorias, empresa, "Mercearia"));
        p.setUnidadeMedida(UnidadeMedida.UN);
        p.setStatus(true);
        return produtos.saveAndFlush(p);
    }

    private void central(Produto p, String operacao, String quantidade) throws Exception {
        mvc.perform(post("/estoque-empresa/{id}/" + operacao, p.getIdProduto())
                        .header("Authorization", bearer(admin)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantidade\":" + quantidade + ",\"motivo\":\"Teste\"}"))
                .andExpect(status().isOk());
    }

    private ResultActions disponibilizar(Produto p, String quantidade) throws Exception {
        return mvc.perform(post("/condominios/{id}/estoque", condominio.getIdCondominio())
                        .header("Authorization", bearer(admin)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"produtoId\":\"" + p.getIdProduto() + "\",\"quantidade\":" + quantidade
                                + ",\"ativo\":true}"))
                .andExpect(status().isOk());
    }
}
