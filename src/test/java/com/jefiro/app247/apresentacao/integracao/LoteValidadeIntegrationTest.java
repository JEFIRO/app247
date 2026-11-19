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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Lote e validade lidos do grupo rastro da NF-e e a lista de validades do estoque central. */
class LoteValidadeIntegrationTest extends IntegracaoBase {
    private static final String NFE = "/estoque-empresa/notas-fiscais";
    private static final LocalDate HOJE = LocalDate.now(ZoneId.of("America/Sao_Paulo"));

    @Autowired ProdutoRepository produtos;
    @Autowired CategoriaProdutoRepository categorias;
    private User admin;

    @BeforeEach
    void cenario() {
        String sufixo = UUID.randomUUID().toString().substring(0, 8);
        Empresa empresa = empresas.saveAndFlush(Empresa.builder().razaoSocial("Mundo " + sufixo)
                .nomeFantasia("Mundo " + sufixo).cnpj("24.700.000/0001-62")
                .email(sufixo + "@empresa.test").ativo(true).build());
        admin = novoUsuario(empresa, "39053344705", RoleUser.ADMIN);
        Produto agua = new Produto();
        agua.setEmpresa(empresa);
        agua.setCodigoInterno("AGUA-500");
        agua.setNome("Água 500ml");
        agua.setPreco(new BigDecimal("2.50"));
        agua.setCategoria(CategoriaTeste.de(categorias, empresa, "Bebidas"));
        agua.setUnidadeMedida(UnidadeMedida.UN);
        agua.adicionarCodigoBarras("7890000000024", "EAN", true);
        produtos.saveAndFlush(agua);
    }

    @Test
    @DisplayName("Lê os lotes de cada item, avisa lote vencido e lista as validades depois da entrada")
    void lotesEValidades() throws Exception {
        JsonNode nota = corpo(enviarXml().andExpect(status().isOk()));
        String id = nota.get("id").asText();
        JsonNode agua = nota.get("itens").get(0);
        JsonNode refri = nota.get("itens").get(1);
        JsonNode bombom = nota.get("itens").get(2);
        JsonNode salgadinho = nota.get("itens").get(3);

        // Água: dois lotes, da validade mais próxima para a mais distante.
        assertThat(agua.get("lotes")).hasSize(2);
        assertThat(agua.get("lotes").get(0).get("numeroLote").asText()).isEqualTo("L2611B");
        assertThat(agua.get("lotes").get(0).get("dataValidade").asText()).isEqualTo(HOJE.plusDays(67).toString());
        assertThat(agua.get("lotes").get(0).get("quantidade").decimalValue()).isEqualByComparingTo("1");
        assertThat(refri.get("lotes").get(0).get("dataFabricacao").asText()).isNotBlank();
        assertThat(salgadinho.get("lotes")).isEmpty();

        // 12 por fardo/caixa: os lotes passam a contar unidades.
        JsonNode ajustada = corpo(ajustar(id, agua.get("id").asText(), "{\"fatorConversao\":12}"));
        assertThat(ajustada.get("itens").get(0).get("lotes").get(0).get("quantidadeEntrada").decimalValue())
                .isEqualByComparingTo("12");
        ajustar(id, refri.get("id").asText(), "{\"fatorConversao\":12,\"precoVenda\":5.50}");
        // Lote vencido não bloqueia, mas avisa (depois do preço, que é pendência).
        JsonNode comPreco = corpo(ajustar(id, bombom.get("id").asText(), "{\"precoVenda\":1.50}"));
        assertThat(comPreco.get("itens").get(2).get("status").asText()).isEqualTo("AVISO");
        assertThat(comPreco.get("itens").get(2).get("mensagem").asText()).startsWith("Lote B0901 vencido em");
        ajustar(id, salgadinho.get("id").asText(), "{\"precoVenda\":4.50}");

        // Antes de confirmar, nada aparece nas validades.
        assertThat(corpo(validades(365, true))).isEmpty();
        mvc.perform(post(NFE + "/" + id + "/confirmar").header("Authorization", bearer(admin)))
                .andExpect(status().isOk());

        // 60 dias: refri (vence em 21) e o bombom vencido; os lotes de água ficam de fora.
        JsonNode lista = corpo(validades(60, false));
        assertThat(lista).hasSize(2);
        assertThat(lista.get(0).get("numeroLote").asText()).isEqualTo("B0901");
        assertThat(lista.get(0).get("situacao").asText()).isEqualTo("VENCIDO");
        assertThat(lista.get(0).get("diasParaVencer").asLong()).isEqualTo(-13);
        // Sem quantidade no lote e lote único: vale a entrada inteira do item.
        assertThat(lista.get(0).get("quantidadeRecebida").decimalValue()).isEqualByComparingTo("30");
        assertThat(lista.get(1).get("numeroLote").asText()).isEqualTo("R1102");
        assertThat(lista.get(1).get("situacao").asText()).isEqualTo("VENCE_EM_BREVE");
        assertThat(lista.get(1).get("quantidadeRecebida").decimalValue()).isEqualByComparingTo("24");
        assertThat(lista.get(1).get("saldoCentral").decimalValue()).isEqualByComparingTo("24");
        assertThat(lista.get(1).get("fornecedor").asText()).isEqualTo("DISTRIBUIDORA EXEMPLO LTDA");

        // Um ano: entram os dois lotes de água, 12 unidades cada.
        JsonNode ano = corpo(validades(365, false));
        assertThat(ano).hasSize(4);
        assertThat(ano.get(2).get("numeroLote").asText()).isEqualTo("L2611B");
        assertThat(ano.get(2).get("situacao").asText()).isEqualTo("NO_PRAZO");
        assertThat(ano.get(3).get("quantidadeRecebida").decimalValue()).isEqualByComparingTo("12");

        mvc.perform(get(NFE + "/validades?dias=900").header("Authorization", bearer(admin)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Lembra as unidades por embalagem do fornecedor na próxima NF-e")
    void lembraFator() throws Exception {
        JsonNode primeira = corpo(enviarXml().andExpect(status().isOk()));
        String id = primeira.get("id").asText();
        JsonNode itens = primeira.get("itens");
        ajustar(id, itens.get(0).get("id").asText(), "{\"fatorConversao\":12}");
        ajustar(id, itens.get(1).get("id").asText(), "{\"fatorConversao\":12,\"precoVenda\":5.50}");
        ajustar(id, itens.get(2).get("id").asText(), "{\"precoVenda\":1.50}");
        ajustar(id, itens.get(3).get("id").asText(), "{\"precoVenda\":4.50}");
        mvc.perform(post(NFE + "/" + id + "/confirmar").header("Authorization", bearer(admin)))
                .andExpect(status().isOk());

        // Outra nota do mesmo fornecedor: água (FD) e refrigerante (CX) já chegam com 12.
        byte[] xml = getClass().getResourceAsStream("/nfe/nfe-exemplo-3.xml").readAllBytes();
        JsonNode segunda = corpo(mvc.perform(multipart(NFE + "/xml")
                .file(new MockMultipartFile("file", "nfe.xml", "application/xml", xml))
                .header("Authorization", bearer(admin))).andExpect(status().isOk()));
        JsonNode agua = segunda.get("itens").get(0);
        assertThat(agua.get("fatorConversao").decimalValue()).isEqualByComparingTo("12");
        assertThat(agua.get("fatorLembrado").asBoolean()).isTrue();
        assertThat(agua.get("quantidadeEntrada").decimalValue()).isEqualByComparingTo("24");
        assertThat(agua.get("status").asText()).isEqualTo("PRONTO");
        assertThat(agua.get("mensagem").asText()).endsWith("12 por FD, como na última nota");
        assertThat(segunda.get("itens").get(1).get("fatorLembrado").asBoolean()).isTrue();
        // Picolé nunca veio deste fornecedor: segue pedindo o fator.
        JsonNode picole = segunda.get("itens").get(2);
        assertThat(picole.get("fatorLembrado").asBoolean()).isFalse();
        assertThat(picole.get("mensagem").asText()).contains("unidades vêm em cada CX");

        // Mudou a embalagem: o fator digitado vale e deixa de ser o lembrado.
        JsonNode mudou = corpo(ajustar(segunda.get("id").asText(), agua.get("id").asText(), "{\"fatorConversao\":6}"));
        assertThat(mudou.get("itens").get(0).get("fatorLembrado").asBoolean()).isFalse();
        assertThat(mudou.get("itens").get(0).get("quantidadeEntrada").decimalValue()).isEqualByComparingTo("12");
    }

    /** Validades do XML de exemplo trocadas por datas relativas a hoje, para o teste não envelhecer. */
    private ResultActions enviarXml() throws Exception {
        String xml = new String(getClass().getResourceAsStream("/nfe/nfe-exemplo-4.xml").readAllBytes(),
                StandardCharsets.UTF_8)
                .replace("<dVal>2027-05-10</dVal>", "<dVal>" + HOJE.plusDays(180) + "</dVal>")
                .replace("<dVal>2027-01-20</dVal>", "<dVal>" + HOJE.plusDays(67) + "</dVal>")
                .replace("<dVal>2026-12-05</dVal>", "<dVal>" + HOJE.plusDays(21) + "</dVal>")
                .replace("<dVal>2026-11-01</dVal>", "<dVal>" + HOJE.minusDays(13) + "</dVal>");
        return mvc.perform(multipart(NFE + "/xml")
                .file(new MockMultipartFile("file", "nfe.xml", "application/xml", xml.getBytes(StandardCharsets.UTF_8)))
                .header("Authorization", bearer(admin)));
    }

    private ResultActions validades(int dias, boolean semEstoque) throws Exception {
        return mvc.perform(get(NFE + "/validades?dias=" + dias + "&semEstoque=" + semEstoque)
                .header("Authorization", bearer(admin))).andExpect(status().isOk());
    }

    private ResultActions ajustar(String notaId, String itemId, String body) throws Exception {
        return mvc.perform(put(NFE + "/" + notaId + "/itens/" + itemId).header("Authorization", bearer(admin))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
    }
}
