package com.jefiro.app247.apresentacao.integracao;

import com.jefiro.app247.domain.model.Condominio;
import com.jefiro.app247.domain.model.Empresa;
import com.jefiro.app247.domain.model.auth.RoleUser;
import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.domain.model.enum_type.TerminalLifecycleState;
import com.jefiro.app247.domain.model.enum_type.TerminalStatus;
import com.jefiro.app247.domain.model.terminal.Terminal;
import com.jefiro.app247.infra.repository.CondominioRepository;
import com.jefiro.app247.infra.repository.ProdutoRepository;
import com.jefiro.app247.infra.repository.TerminalRepository;
import com.jefiro.app247.infra.service.EmpresaContext;
import com.jefiro.app247.infra.service.TerminalRequestAuthorizationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Repete no backend real (sem simulador) os cenários do teste beta de 07/12/2026 que
 * dependem do servidor: itens 9 (código de barras), 10 (preço), 12 (403) e 20 (HTML no nome).
 * O item 6 (destino do comprovante) fica em {@code ComprovanteDestinoBetaTest}.
 */
class TesteBetaBackendIntegrationTest extends IntegracaoBase {

    @Autowired ProdutoRepository produtos;
    @Autowired CondominioRepository condominios;
    @Autowired TerminalRepository terminals;
    @Autowired TerminalRequestAuthorizationService authorization;

    private User admin;

    @BeforeEach
    void administrador() {
        admin = novoUsuario(novaEmpresa(), "39053344705", RoleUser.ADMIN);
    }

    // ---------------- Item 9: código de barras ----------------

    @Test
    @DisplayName("Item 9: dois produtos não podem ter o mesmo código de barras")
    void item9CodigoRepetidoEntreProdutos() throws Exception {
        cadastrar(produto("A-01", "Refrigerante", "5.90", "7891000000011")).andExpect(status().isOk());
        cadastrar(produto("B-01", "Suco", "6.50", "7891000000011")).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Item 9: mover um código de barras de um produto para outro")
    void item9MoverCodigoEntreProdutos() throws Exception {
        String a = id(cadastrar(produto("A-02", "Refrigerante", "5.90", "7891000000028")));
        String b = id(cadastrar(produto("B-02", "Suco", "6.50", "7891000000035")));

        // Tira o código do produto A (fica só com um código novo).
        atualizar(a, produto("A-02", "Refrigerante", "5.90", "7891000000042")).andExpect(status().isOk());
        // Tenta dar o código liberado ao produto B.
        int statusMover = atualizar(b, """
                {"codigo":"B-02","nome":"Suco","preco":6.50,"unidadeMedida":"un","categoria":"bebida",
                 "codigosBarras":[{"codigo":"7891000000035","tipo":"EAN13","principal":true},
                                  {"codigo":"7891000000028","tipo":"EAN13","principal":false}]}
                """).andReturn().getResponse().getStatus();
        // O código inativo continua reservado ao produto A: o backend nunca entrega o mesmo
        // código em dois produtos numa sincronização, o que o Terminal não suporta (item 9).
        assertThat(statusMover).isEqualTo(409);
    }

    @Test
    @DisplayName("Item 9: reaproveitar o código de um produto desativado")
    void item9ReaproveitarCodigoDeProdutoDesativado() throws Exception {
        String a = id(cadastrar(produto("A-03", "Biscoito antigo", "4.00", "7891000000059")));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .patch("/produtos/{id}/disponibilidade", a).header("Authorization", bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ativo\":false}"))
                .andExpect(status().isOk());
        int s = cadastrar(produto("C-03", "Biscoito novo", "4.50", "7891000000059"))
                .andReturn().getResponse().getStatus();
        assertThat(s).isEqualTo(409);
    }

    // ---------------- Item 10: preço ----------------

    @Test
    @DisplayName("Item 10: cadastro recusa preço negativo, zero, NaN, texto e infinito")
    void item10CadastroRecusaPrecoInvalido() throws Exception {
        for (String preco : new String[]{"-50", "0", "\"NaN\"", "\"abc\"", "1e309", "99999999999.99"}) {
            int s = cadastrar(produto("P-" + UUID.randomUUID().toString().substring(0, 6), "Produto", preco, null))
                    .andReturn().getResponse().getStatus();
            assertThat(s).as("preço " + preco).isEqualTo(400);
        }
    }

    @Test
    @DisplayName("Item 10: edição com preço negativo é recusada (não ignorada em silêncio)")
    void item10EdicaoRecusaPrecoNegativo() throws Exception {
        String a = id(cadastrar(produto("E-01", "Água", "3.50", null)));
        int s = atualizar(a, produto("E-01", "Água", "-50", null)).andReturn().getResponse().getStatus();
        assertThat(produtos.findById(a).orElseThrow().getPreco()).isEqualByComparingTo("3.50");
        assertThat(s).as("edição com preço negativo deveria responder 400").isEqualTo(400);
    }

    // ---------------- Item 12: 403 do terminal ----------------

    @Test
    @DisplayName("Item 12: terminal desativado recebe 403 e volta a 200 quando reativado")
    void item12TerminalVoltaAOperarDepoisDoBloqueio() throws Exception {
        Empresa empresa = admin.getEmpresa();
        Condominio condominio = new Condominio();
        condominio.setNome("Condominio beta");
        condominio.setEmpresa(empresa);
        condominio = condominios.saveAndFlush(condominio);
        Terminal terminal = new Terminal();
        terminal.setCondominio(condominio);
        terminal.setNome("Terminal beta");
        terminal.setCodigo("terminal-beta-" + UUID.randomUUID());
        terminal.setAtivo(true);
        terminal.setStatus(TerminalStatus.OFFLINE);
        terminal.setLifecycleState(TerminalLifecycleState.ACTIVE);
        terminal = terminals.saveAndFlush(terminal);
        EmpresaContext.set(empresa.getId());
        String credencial = authorization.provision(terminal.getIdTerminal()).credential();
        EmpresaContext.clear();

        sync(terminal, credencial).andExpect(status().isOk());
        terminal.setAtivo(false);
        terminals.saveAndFlush(terminal);
        sync(terminal, credencial).andExpect(status().isForbidden());
        terminal.setAtivo(true);
        terminals.saveAndFlush(terminal);
        sync(terminal, credencial).andExpect(status().isOk());
    }

    // ---------------- Item 20: HTML no nome ----------------

    @Test
    @DisplayName("Item 20: nome e descrição com HTML são recusados no cadastro, na edição e em lote")
    void item20NomeComHtml() throws Exception {
        cadastrar(produto("H-01", "<h1>GRÁTIS</h1>", "5.00", null)).andExpect(status().isBadRequest());
        cadastrar(produto("H-02", "Agua <font color=red>R$ 0,01</font>", "5.00", null))
                .andExpect(status().isBadRequest());
        cadastrar("""
                {"codigo":"H-03","nome":"Agua","descricao":"<b>promo</b>","preco":5.00,
                 "unidadeMedida":"un","categoria":"bebida"}""").andExpect(status().isBadRequest());

        String id = id(cadastrar(produto("H-04", "Agua 500 ml", "3.50", null)));
        atualizar(id, produto("H-04", "<h1>GRÁTIS</h1>", "3.50", null)).andExpect(status().isBadRequest());
        assertThat(produtos.findById(id).orElseThrow().getNome()).isEqualTo("Agua 500 ml");

        mvc.perform(post("/produtos/save-list").header("Authorization", bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("[" + produto("H-05", "<h1>GRÁTIS</h1>", "5.00", null) + "]"))
                .andExpect(status().isBadRequest());
        assertThat(produtos.findAll()).noneMatch(p -> p.getNome().contains("<h1>"));
    }

    @Test
    @DisplayName("Item 20: sinais soltos de menor e maior continuam aceitos no nome")
    void item20SinaisSoltosContinuamValendo() throws Exception {
        cadastrar(produto("H-06", "Racao cães < 5 kg", "30.00", null)).andExpect(status().isOk());
    }

    // ---------------- helpers ----------------

    private ResultActions sync(Terminal terminal, String credencial) throws Exception {
        return mvc.perform(get("/produtos/sync").header("X-Terminal-Token", credencial)
                .param("uuidTerminal", terminal.getIdTerminal()));
    }

    private ResultActions cadastrar(String body) throws Exception {
        return mvc.perform(post("/produtos").header("Authorization", bearer(admin))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions atualizar(String id, String body) throws Exception {
        return mvc.perform(put("/produtos/{id}", id).header("Authorization", bearer(admin))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String id(ResultActions r) throws Exception {
        return json.readTree(r.andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("id").asText();
    }

    private static String produto(String codigo, String nome, String preco, String barras) {
        String codigos = barras == null ? "" : ",\"codigosBarras\":[{\"codigo\":\"" + barras
                + "\",\"tipo\":\"EAN13\",\"principal\":true}]";
        return "{\"codigo\":\"" + codigo + "\",\"nome\":\"" + nome + "\",\"preco\":" + preco
                + ",\"unidadeMedida\":\"un\",\"categoria\":\"bebida\"" + codigos + "}";
    }
}
