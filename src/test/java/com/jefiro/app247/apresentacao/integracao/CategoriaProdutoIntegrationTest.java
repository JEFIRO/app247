package com.jefiro.app247.apresentacao.integracao;

import com.fasterxml.jackson.databind.JsonNode;
import com.jefiro.app247.CategoriaTeste;
import com.jefiro.app247.domain.model.Empresa;
import com.jefiro.app247.domain.model.Produto;
import com.jefiro.app247.domain.model.auth.RoleUser;
import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.domain.model.enum_type.UnidadeMedida;
import com.jefiro.app247.infra.repository.CategoriaProdutoRepository;
import com.jefiro.app247.infra.repository.ProdutoRepository;
import com.jefiro.app247.infra.service.CategoriaProdutoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Categorias da Empresa ({@code /categorias-produto}) e a margem de cada uma aplicada ao preço
 * na entrada por NF-e, sempre sobre o custo de uma unidade.
 */
class CategoriaProdutoIntegrationTest extends IntegracaoBase {
    private static final String URL = "/categorias-produto";
    private static final String NFE = "/estoque-empresa/notas-fiscais";

    @Autowired ProdutoRepository produtos;
    @Autowired CategoriaProdutoRepository categorias;
    private User admin;
    private Produto agua;

    @BeforeEach
    void cenario() {
        String sufixo = UUID.randomUUID().toString().substring(0, 8);
        Empresa empresa = empresas.saveAndFlush(Empresa.builder().razaoSocial("Mundo " + sufixo)
                .nomeFantasia("Mundo " + sufixo).cnpj("24.700.000/0001-62")
                .email(sufixo + "@empresa.test").ativo(true).build());
        admin = novoUsuario(empresa, "39053344705", RoleUser.ADMIN);
        agua = new Produto();
        agua.setEmpresa(empresa);
        agua.setCodigoInterno("AGUA-500");
        agua.setNome("Água 500ml");
        agua.setPreco(new BigDecimal("3.00"));
        agua.setCategoria(CategoriaTeste.de(categorias, empresa, "Bebidas"));
        agua.setUnidadeMedida(UnidadeMedida.UN);
        agua.adicionarCodigoBarras("7890000000024", "EAN", true);
        agua = produtos.saveAndFlush(agua);
    }

    @Test
    @DisplayName("Empresa começa com as cinco categorias e cadastra, renomeia e apaga as suas")
    void cadastro() throws Exception {
        mvc.perform(get(URL).header("Authorization", bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categorias.length()").value(5))
                .andExpect(jsonPath("$.naoReduzirPreco").value(true))
                .andExpect(jsonPath("$.categorias[?(@.nome=='Bebidas')].totalProdutos").value(1));

        String id = corpo(enviar(post(URL), "{\"nome\":\"  Sorvetes \",\"margemPercentual\":45}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nome").value("Sorvetes"))
                .andExpect(jsonPath("$.margemPercentual").value(45.0))).get("id").asText();
        enviar(post(URL), "{\"nome\":\"sorvetes\"}").andExpect(status().isConflict());
        enviar(put(URL + "/" + id), "{\"nome\":\"Picolés\",\"semMargem\":true}")
                .andExpect(jsonPath("$.nome").value("Picolés"))
                .andExpect(jsonPath("$.margemPercentual").doesNotExist());
        enviar(post(URL), "{\"nome\":\"Caro\",\"margemPercentual\":1001}").andExpect(status().isBadRequest());

        mvc.perform(delete(URL + "/" + id).header("Authorization", bearer(admin))).andExpect(status().isNoContent());
        mvc.perform(delete(URL + "/" + agua.getCategoriaId()).header("Authorization", bearer(admin)))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Margem sobre o custo da unidade, arredondada para cima nos 10 centavos")
    void calculoDoPreco() {
        assertThat(CategoriaProdutoService.precoComMargem(new BigDecimal("4.00"), new BigDecimal("30")))
                .isEqualByComparingTo("5.20");
        assertThat(CategoriaProdutoService.precoComMargem(new BigDecimal("4.10"), new BigDecimal("30")))
                .isEqualByComparingTo("5.40");
        assertThat(CategoriaProdutoService.precoComMargem(new BigDecimal("4.00"), null)).isNull();
    }

    @Test
    @DisplayName("NF-e: preço sai da margem, converte a caixa em unidades e não baixa o preço atual")
    void margemNaNota() throws Exception {
        String bebidas = agua.getCategoriaId();
        enviar(put(URL + "/" + bebidas), "{\"margemPercentual\":30}").andExpect(status().isOk());

        JsonNode nota = corpo(enviarXml());
        String id = nota.get("id").asText();
        JsonNode refri = nota.get("itens").get(0);
        // Caixa sem as unidades por embalagem: a margem espera o fator (36,00 não é custo de uma lata).
        assertThat(refri.get("embalagem").asBoolean()).isTrue();
        assertThat(refri.path("precoVenda").isNull() || refri.path("precoVenda").isMissingNode()).isTrue();
        assertThat(refri.get("mensagem").asText()).contains("unidades vêm em cada CX");
        assertThat(nota.get("naoReduzirPreco").asBoolean()).isTrue();
        // Água: custo 1,20 + 30% = 1,60, menor que os 3,00 atuais; a regra mantém 3,00.
        JsonNode itemAgua = nota.get("itens").get(1);
        assertThat(itemAgua.get("precoAtual").decimalValue()).isEqualByComparingTo("3.00");
        assertThat(itemAgua.get("precoVenda").decimalValue()).isEqualByComparingTo("3.00");
        // Biscoito vai para Doces, que não tem margem: segue pendente de preço.
        assertThat(nota.get("itens").get(2).get("categoria").asText()).isEqualTo("Doces");
        assertThat(nota.get("itens").get(2).get("status").asText()).isEqualTo("PENDENTE");

        // Vinculada a um produto do catálogo, a caixa sem fator mantém o preço atual (não vira 36,00 + 30%).
        ajustar(id, refri.get("id").asText(),
                "{\"acao\":\"VINCULAR\",\"produtoId\":\"" + agua.getIdProduto() + "\"}")
                .andExpect(jsonPath("$.itens[0].precoAtual").value(3.0))
                .andExpect(jsonPath("$.itens[0].precoVenda").value(3.0))
                .andExpect(jsonPath("$.itens[0].status").value("AVISO"));

        // Caixa com 12: custo da unidade 3,00 + 30% = 3,90 (sobe acima dos 3,00 atuais).
        ajustar(id, refri.get("id").asText(), "{\"fatorConversao\":12}")
                .andExpect(jsonPath("$.itens[0].precoVenda").value(3.9))
                .andExpect(jsonPath("$.itens[0].status").value("PRONTO"));
        // Preço digitado vale; "usar margem" volta ao calculado.
        ajustar(id, refri.get("id").asText(), "{\"precoVenda\":4.50}")
                .andExpect(jsonPath("$.itens[0].precoAutomatico").value(false));
        ajustar(id, refri.get("id").asText(), "{\"usarMargem\":true}")
                .andExpect(jsonPath("$.itens[0].precoVenda").value(3.9));
    }

    @Test
    @DisplayName("Com a regra desligada, custo menor baixa o preço do produto ao confirmar")
    void regraDesligada() throws Exception {
        enviar(put(URL + "/regras"), "{\"naoReduzirPreco\":false}")
                .andExpect(jsonPath("$.naoReduzirPreco").value(false));
        enviar(put(URL + "/" + agua.getCategoriaId()), "{\"margemPercentual\":30}");

        JsonNode nota = corpo(enviarXml());
        String id = nota.get("id").asText();
        assertThat(nota.get("itens").get(1).get("precoVenda").decimalValue()).isEqualByComparingTo("1.60");
        assertThat(nota.get("itens").get(1).get("mensagem").asText()).contains("R$ 3,00 → R$ 1,60");
        for (int i : new int[]{0, 2, 3}) {
            ajustar(id, nota.get("itens").get(i).get("id").asText(), "{\"precoVenda\":9.90,\"fatorConversao\":1}");
        }
        mvc.perform(post(NFE + "/" + id + "/confirmar").header("Authorization", bearer(admin)))
                .andExpect(status().isOk());
        assertThat(produtos.findById(agua.getIdProduto()).orElseThrow().getPreco()).isEqualByComparingTo("1.60");
    }

    private ResultActions enviar(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder req,
                                 String body) throws Exception {
        return mvc.perform(req.header("Authorization", bearer(admin))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions enviarXml() throws Exception {
        byte[] xml = getClass().getResourceAsStream("/nfe/nfe-exemplo.xml").readAllBytes();
        return mvc.perform(multipart(NFE + "/xml")
                .file(new MockMultipartFile("file", "nfe.xml", "application/xml", xml))
                .header("Authorization", bearer(admin)));
    }

    private ResultActions ajustar(String notaId, String itemId, String body) throws Exception {
        return enviar(put(NFE + "/" + notaId + "/itens/" + itemId), body).andExpect(status().isOk());
    }
}
