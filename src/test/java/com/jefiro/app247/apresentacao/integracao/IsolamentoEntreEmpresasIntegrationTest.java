package com.jefiro.app247.apresentacao.integracao;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jayway.jsonpath.JsonPath;
import com.jefiro.app247.domain.model.Empresa;
import com.jefiro.app247.domain.model.auth.RoleUser;
import com.jefiro.app247.domain.model.auth.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import jakarta.servlet.ServletException;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Isolamento entre empresas no painel administrativo (IDOR).
 *
 * <p>Para cada rota com ID de recurso, o admin da Empresa B tenta usar o ID de um recurso da
 * Empresa A. A resposta precisa ser um erro idêntico (status e corpo) ao de um ID inexistente:
 * B não acessa o recurso e nem descobre que ele existe. Em seguida o admin da Empresa A faz a
 * mesma chamada, com o mesmo corpo, e precisa ter sucesso: esse controle positivo prova que a
 * recusa veio da checagem de tenant, não de corpo inválido, rota errada ou cenário quebrado.
 *
 * <p>Também cobre o caso de IDs de outra empresa enviados no corpo da requisição, partindo de
 * um recurso legítimo da própria Empresa B.
 *
 * <p>Pedidos, vendas, reembolso e comprovante ficam em {@code AcessoPedidoAlheioIntegrationTest}.
 */
class IsolamentoEntreEmpresasIntegrationTest extends IntegracaoBase {

    @MockitoBean StringRedisTemplate redis;
    @MockitoBean(name = "redisTemplate") RedisTemplate<String, Object> redisTemplate;

    private User adminA;
    private User adminB;
    private Dados a;
    private Dados b;

    /** IDs dos recursos de uma empresa, criados pela própria API no {@link #cenario()}. */
    record Dados(String empresa, String condominio, String condominioVazio, String terminal,
                 String terminalComCredencial, String categoria, String categoriaVazia, String produto,
                 String codigoProduto, String promocao, String planograma, String posicao,
                 String planogramaProduto, String inventario, String inventarioItem, String transferencia,
                 String recompensa, String gerente, String convite) {}

    /** IDs que não existem em empresa nenhuma: a resposta do intruso precisa ser igual a esta. */
    private static final Dados FANTASMA = new Dados(uuid(), uuid(), uuid(), uuid(), uuid(), uuid(), uuid(), uuid(),
            "COD-INEXISTENTE", uuid(), uuid(), uuid(), uuid(), uuid(), uuid(), uuid(), uuid(), uuid(), uuid());

    /** Status e corpo de uma resposta; exceção não tratada vira 500 com a mensagem dela. */
    record Resposta(int status, String corpo) {}

    /** Rota atacada: nome legível e a requisição montada a partir dos IDs da empresa alvo. */
    record Rota(String nome, Function<Dados, MockHttpServletRequestBuilder> requisicao) {
        @Override public String toString() { return nome; }
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void cenario() throws Exception {
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        ListOperations<String, Object> lists = mock(ListOperations.class);
        when(redisTemplate.opsForList()).thenReturn(lists);

        Empresa empresaA = novaEmpresa();
        Empresa empresaB = novaEmpresa();
        adminA = novoUsuario(empresaA, "39053344705", RoleUser.ADMIN);
        adminB = novoUsuario(empresaB, "52998224725", RoleUser.ADMIN);
        a = criarRecursos(empresaA, adminA, "11144477735");
        b = criarRecursos(empresaB, adminB, "86288366757");
    }

    // ---------------------------------------------------------------------------------------------
    // ID de outra empresa na URL
    // ---------------------------------------------------------------------------------------------

    @ParameterizedTest(name = "{0}")
    @MethodSource("rotasComIdNaUrl")
    void adminDeOutraEmpresaNaoAcessaRecursoPeloId(Rota rota) throws Exception {
        Resposta intruso = executar(rota.requisicao().apply(a), adminB);
        Resposta inexistente = executar(rota.requisicao().apply(FANTASMA), adminB);
        assertThat(intruso.status())
                .as("%s com token da Empresa B não pode ter sucesso; corpo: %s", rota.nome(), intruso.corpo())
                .isBetween(400, 599);
        assertThat(intruso)
                .as("%s: recurso da Empresa A deve ser indistinguível de ID inexistente", rota.nome())
                .isEqualTo(inexistente);

        Resposta dono = executar(rota.requisicao().apply(a), adminA);
        assertThat(dono.status())
                .as("controle: %s com token da Empresa A deveria ter sucesso; corpo: %s", rota.nome(), dono.corpo())
                .isBetween(200, 299);
    }

    static Stream<Rota> rotasComIdNaUrl() {
        return Stream.of(
                // Empresa
                rota("GET /empresas/{id}", d -> get("/empresas/{id}", d.empresa())),
                rota("PUT /empresas/{id}", d -> json(put("/empresas/{id}", d.empresa()), """
                        {"razaoSocial":"Razão","nomeFantasia":"Fantasia","cnpj":"11222333000181",
                         "email":"contato@empresa.test","telefone":"11999999999","cep":"01001000",
                         "logradouro":"Rua","numero":"1","bairro":"Centro","cidade":"São Paulo","estado":"SP"}""")),

                // Condomínio
                rota("GET /condominios/{id}", d -> get("/condominios/{id}", d.condominio())),
                rota("PUT /condominios/{id}", d -> json(put("/condominios/{id}", d.condominio()),
                        "{\"nome\":\"Renomeado\"}")),
                rota("DELETE /condominios/{id}", d -> delete("/condominios/{id}", d.condominioVazio())),

                // Terminal
                rota("POST /condominios/{id}/terminais", d -> json(post("/condominios/{id}/terminais",
                        d.condominio()), "{\"nome\":\"Intruso\"}")),
                rota("GET /condominios/{id}/terminais", d -> get("/condominios/{id}/terminais", d.condominio())),
                rota("GET /terminais/{id}", d -> get("/terminais/{id}", d.terminal())),
                rota("PUT /terminais/{id}", d -> json(put("/terminais/{id}", d.terminal()),
                        "{\"nome\":\"Renomeado\"}")),
                rota("POST /terminais/{id}/credential", d -> post("/terminais/{id}/credential", d.terminal())),
                rota("POST /terminais/{id}/credential/rotate",
                        d -> post("/terminais/{id}/credential/rotate", d.terminalComCredencial())),
                rota("DELETE /terminais/{id}/credential",
                        d -> delete("/terminais/{id}/credential", d.terminalComCredencial())),
                rota("GET /terminais/{id}/telemetria", d -> get("/terminais/{id}/telemetria", d.terminal())),
                rota("GET /terminais/{id}/telemetria/historico",
                        d -> get("/terminais/{id}/telemetria/historico", d.terminal())),
                rota("GET /terminais/{id}/telemetria/alertas",
                        d -> get("/terminais/{id}/telemetria/alertas", d.terminal())),

                // Estoque do condomínio
                rota("GET /condominios/{id}/estoque", d -> get("/condominios/{id}/estoque", d.condominio())
                        .param("page", "0")),
                rota("GET /condominios/{id}/estoque/movimentacoes",
                        d -> get("/condominios/{id}/estoque/movimentacoes", d.condominio()).param("page", "0")),
                rota("POST /condominios/{id}/estoque", d -> json(post("/condominios/{id}/estoque", d.condominioVazio()),
                        "{\"produtoId\":\"" + d.produto() + "\",\"quantidade\":1}")),
                rota("POST /condominios/{id}/estoque/{produto}/entrada",
                        d -> json(post("/condominios/{id}/estoque/{p}/entrada", d.condominio(), d.produto()),
                                "{\"quantidade\":1,\"motivo\":\"Teste\"}")),
                rota("PUT /condominios/{id}/estoque/{produto}",
                        d -> json(put("/condominios/{id}/estoque/{p}", d.condominio(), d.produto()),
                                "{\"quantidade\":3,\"motivo\":\"Teste\"}")),
                rota("DELETE /condominios/{id}/estoque/{produto}",
                        d -> delete("/condominios/{id}/estoque/{p}", d.condominio(), d.produto())),

                // Estoque central
                rota("POST /estoque-empresa/{produto}/entrada", d -> json(post("/estoque-empresa/{p}/entrada",
                        d.produto()), "{\"quantidade\":1,\"motivo\":\"Teste\"}")),
                rota("POST /estoque-empresa/{produto}/saida", d -> json(post("/estoque-empresa/{p}/saida",
                        d.produto()), "{\"quantidade\":1,\"motivo\":\"Teste\"}")),
                rota("PUT /estoque-empresa/{produto}", d -> json(put("/estoque-empresa/{p}", d.produto()),
                        "{\"quantidade\":5,\"motivo\":\"Teste\"}")),

                // Produto
                rota("GET /produtos/{codigo}", d -> get("/produtos/{codigo}", d.codigoProduto())),
                rota("GET /produtos/{id}/disponibilidade-condominios",
                        d -> get("/produtos/{id}/disponibilidade-condominios", d.produto())),
                rota("PUT /produtos/{id}", d -> json(put("/produtos/{id}", d.produto()), """
                        {"codigo":"%s","nome":"Renomeado","preco":3.50,"unidadeMedida":"UN","categoria":"Importados"}"""
                        .formatted(d.codigoProduto()))),
                rota("PATCH /produtos/{id}/disponibilidade", d -> json(patch("/produtos/{id}/disponibilidade",
                        d.produto()), "{\"ativo\":false}")),
                rota("PUT /produtos/{id}/disponibilidade-todos-condominios",
                        d -> json(put("/produtos/{id}/disponibilidade-todos-condominios", d.produto()),
                                "{\"ativo\":true}")),

                // Categoria
                rota("PUT /categorias-produto/{id}", d -> json(put("/categorias-produto/{id}", d.categoria()),
                        "{\"nome\":\"Renomeada\"}")),
                rota("DELETE /categorias-produto/{id}", d -> delete("/categorias-produto/{id}", d.categoriaVazia())),

                // Promoção
                rota("GET /promocoes/{id}", d -> get("/promocoes/{id}", d.promocao())),
                rota("PUT /promocoes/{id}", d -> json(put("/promocoes/{id}", d.promocao()),
                        promocao("Alterada", d.produto()))),
                rota("PATCH /promocoes/{id}/status", d -> json(patch("/promocoes/{id}/status", d.promocao()),
                        "{\"ativo\":false}")),

                // Planograma
                rota("GET /planogramas/{id}", d -> get("/planogramas/{id}", d.planograma())),
                rota("PUT /planogramas/{id}", d -> json(put("/planogramas/{id}", d.planograma()),
                        "{\"nome\":\"Renomeado\"}")),
                rota("POST /planogramas/{id}/posicoes", d -> json(post("/planogramas/{id}/posicoes",
                        d.planograma()), "{\"setor\":\"B\",\"ordem\":2}")),
                rota("PUT /planogramas/posicoes/{id}", d -> json(put("/planogramas/posicoes/{id}", d.posicao()),
                        "{\"setor\":\"C\",\"ordem\":1}")),
                rota("PUT /planogramas/produtos/{id}/posicao/{posicao}",
                        d -> put("/planogramas/produtos/{id}/posicao/{pos}", d.planogramaProduto(), d.posicao())),
                rota("DELETE /planogramas/produtos/{id}",
                        d -> delete("/planogramas/produtos/{id}", d.planogramaProduto())),

                // Inventário
                rota("GET /inventarios/{id}", d -> get("/inventarios/{id}", d.inventario())),
                rota("PUT /inventarios/{id}/itens/{item}/contagem",
                        d -> json(put("/inventarios/{id}/itens/{item}/contagem", d.inventario(), d.inventarioItem()),
                                "{\"quantidadeContada\":10}")),
                rota("POST /inventarios/{id}/cancelar", d -> post("/inventarios/{id}/cancelar", d.inventario())),

                // Transferência
                rota("GET /transferencias-estoque/{id}", d -> get("/transferencias-estoque/{id}", d.transferencia())),
                rota("POST /transferencias-estoque/{id}/confirmar",
                        d -> post("/transferencias-estoque/{id}/confirmar", d.transferencia())),
                rota("POST /transferencias-estoque/{id}/cancelar",
                        d -> post("/transferencias-estoque/{id}/cancelar", d.transferencia())),

                // App Cliente
                rota("GET /admin/app-cliente/recompensas/{id}",
                        d -> get("/admin/app-cliente/recompensas/{id}", d.recompensa())),
                rota("PUT /admin/app-cliente/recompensas/{id}",
                        d -> json(put("/admin/app-cliente/recompensas/{id}", d.recompensa()), recompensa("Alterada"))),
                rota("DELETE /admin/app-cliente/recompensas/{id}",
                        d -> delete("/admin/app-cliente/recompensas/{id}", d.recompensa())),
                rota("GET /admin/app-cliente/condominios/{id}/link-entrada",
                        d -> get("/admin/app-cliente/condominios/{id}/link-entrada", d.condominio())),
                rota("POST /admin/app-cliente/condominios/{id}/link-entrada/regenerar",
                        d -> post("/admin/app-cliente/condominios/{id}/link-entrada/regenerar", d.condominio())),

                // Equipe
                rota("PATCH /admin/equipe/{id}", d -> json(patch("/admin/equipe/{id}", d.gerente()),
                        "{\"ativo\":false}")),
                rota("DELETE /admin/equipe/convites/{id}",
                        d -> delete("/admin/equipe/convites/{id}", d.convite())));
    }

    // ---------------------------------------------------------------------------------------------
    // ID de outra empresa no corpo
    // ---------------------------------------------------------------------------------------------

    /**
     * Rota da própria Empresa B com um ID da Empresa A no corpo: a resposta precisa ser igual à de
     * um ID inexistente. Controle: a mesma chamada só com IDs da própria Empresa B funciona.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("rotasComIdNoCorpo")
    void idDeOutraEmpresaNoCorpoERecusado(String nome, BiFunction<Dados, Dados, MockHttpServletRequestBuilder> requisicao)
            throws Exception {
        Resposta intruso = executar(requisicao.apply(b, a), adminB);
        Resposta inexistente = executar(requisicao.apply(b, FANTASMA), adminB);
        assertThat(intruso.status())
                .as("%s com ID da Empresa A no corpo não pode ter sucesso; corpo: %s", nome, intruso.corpo())
                .isBetween(400, 599);
        assertThat(intruso)
                .as("%s: ID da Empresa A deve ser indistinguível de ID inexistente", nome)
                .isEqualTo(inexistente);

        Resposta proprio = executar(requisicao.apply(b, b), adminB);
        assertThat(proprio.status())
                .as("controle: %s só com IDs da Empresa B deveria ter sucesso; corpo: %s", nome, proprio.corpo())
                .isBetween(200, 299);
    }

    static Stream<Arguments> rotasComIdNoCorpo() {
        return Stream.of(
                Arguments.of("POST /condominios/{proprio}/estoque com produto alheio",
                        ((BiFunction<Dados, Dados, MockHttpServletRequestBuilder>) (dono, alvo) -> json(post("/condominios/{id}/estoque", dono.condominioVazio()),
                                "{\"produtoId\":\"" + alvo.produto() + "\",\"quantidade\":1}"))),
                Arguments.of("POST /promocoes com produto alheio",
                        ((BiFunction<Dados, Dados, MockHttpServletRequestBuilder>) (dono, alvo) -> json(post("/promocoes"), promocao("Nova", alvo.produto())))),
                Arguments.of("POST /promocoes com condomínio alheio",
                        ((BiFunction<Dados, Dados, MockHttpServletRequestBuilder>) (dono, alvo) -> json(post("/promocoes"), """
                                {"nome":"Por condomínio","abrangencia":"CONDOMINIO","condominioId":"%s",
                                 "tipo":"PERCENTUAL","valor":10,"inicio":"%s","fim":"%s","ativo":true,
                                 "produtoIds":["%s"]}""".formatted(alvo.condominio(), inicio(), fim(), dono.produto())))),
                Arguments.of("POST /planogramas/posicoes/{propria}/produtos com produto alheio",
                        ((BiFunction<Dados, Dados, MockHttpServletRequestBuilder>) (dono, alvo) -> json(post("/planogramas/posicoes/{id}/produtos", dono.posicao()),
                                "{\"produtoId\":\"" + alvo.produto() + "\"}"))),
                Arguments.of("POST /inventarios em condomínio alheio",
                        ((BiFunction<Dados, Dados, MockHttpServletRequestBuilder>) (dono, alvo) -> json(post("/inventarios"),
                                "{\"localTipo\":\"CONDOMINIO\",\"localId\":\"" + alvo.condominio() + "\",\"contagemCega\":false}"))),
                Arguments.of("POST /transferencias-estoque para condomínio alheio",
                        ((BiFunction<Dados, Dados, MockHttpServletRequestBuilder>) (dono, alvo) -> json(post("/transferencias-estoque"), """
                                {"condominioDestinoId":"%s","itens":[{"produtoId":"%s","quantidade":1}]}"""
                                .formatted(alvo.condominio(), dono.produto())))),
                Arguments.of("POST /transferencias-estoque com produto alheio",
                        ((BiFunction<Dados, Dados, MockHttpServletRequestBuilder>) (dono, alvo) -> json(post("/transferencias-estoque"), """
                                {"condominioDestinoId":"%s","itens":[{"produtoId":"%s","quantidade":1}]}"""
                                .formatted(dono.condominio(), alvo.produto())))));
    }

    // ---------------------------------------------------------------------------------------------
    // Cenário
    // ---------------------------------------------------------------------------------------------

    /** Cria pela API, como o painel faria, um recurso de cada tipo para a empresa do admin. */
    private Dados criarRecursos(Empresa empresa, User admin, String cpfGerente) throws Exception {
        String condominio = id(criar(admin, post("/condominios"), "{\"nome\":\"Condomínio\"}"), "$.idCondominio");
        String condominioVazio = id(criar(admin, post("/condominios"), "{\"nome\":\"Vazio\"}"), "$.idCondominio");
        String terminal = id(criar(admin, post("/condominios/{id}/terminais", condominio),
                "{\"nome\":\"Terminal\"}"), "$.id");
        String terminalComCredencial = id(criar(admin, post("/condominios/{id}/terminais", condominio),
                "{\"nome\":\"Com credencial\"}"), "$.id");
        criar(admin, post("/terminais/{id}/credential", terminalComCredencial), null);

        String categoria = id(criar(admin, post("/categorias-produto"), "{\"nome\":\"Importados\"}"), "$.id");
        String categoriaVazia = id(criar(admin, post("/categorias-produto"), "{\"nome\":\"Sem produtos\"}"), "$.id");
        String codigo = "COD-" + empresa.getId().substring(0, 8);
        String produto = id(criar(admin, post("/produtos"), """
                {"codigo":"%s","nome":"Água","preco":2.50,"unidadeMedida":"un","categoria":"Importados"}"""
                .formatted(codigo)), "$.id");
        criar(admin, post("/estoque-empresa/{p}/entrada", produto), "{\"quantidade\":10,\"motivo\":\"Compra\"}");
        criar(admin, post("/condominios/{id}/estoque", condominio),
                "{\"produtoId\":\"" + produto + "\",\"quantidade\":0}");

        String promocao = id(criar(admin, post("/promocoes"), promocao("Promo", produto)), "$.id");

        String planograma = id(criar(admin, post("/planogramas"), "{\"nome\":\"Loja\"}"), "$.id");
        String posicao = id(criar(admin, post("/planogramas/{id}/posicoes", planograma),
                "{\"setor\":\"A\",\"ordem\":1}"), "$.posicoes[0].id");
        String planogramaProduto = id(criar(admin, post("/planogramas/posicoes/{id}/produtos", posicao),
                "{\"produtoId\":\"" + produto + "\"}"), "$.posicoes[0].produtos[0].id");

        String inventarioJson = criar(admin, post("/inventarios"), "{\"localTipo\":\"ESTOQUE_EMPRESA\",\"contagemCega\":false}");
        String inventario = id(inventarioJson, "$.id");
        String inventarioItem = id(inventarioJson, "$.itens[0].id");

        String transferencia = id(criar(admin, post("/transferencias-estoque"), """
                {"condominioDestinoId":"%s","itens":[{"produtoId":"%s","quantidade":1}]}"""
                .formatted(condominio, produto)), "$.id");

        String recompensa = id(criar(admin, post("/admin/app-cliente/recompensas"), recompensa("Brinde")), "$.id");

        String gerente = novoUsuario(empresa, cpfGerente, RoleUser.GERENTE).getIdUser();
        String convite = id(criar(admin, post("/admin/equipe/convites"),
                "{\"nome\":\"Convidado\",\"email\":\"convite-" + codigo.toLowerCase()
                        + "@example.test\",\"papel\":\"GERENTE\"}"), "$.id");

        return new Dados(empresa.getId(), condominio, condominioVazio, terminal, terminalComCredencial,
                categoria, categoriaVazia, produto, codigo, promocao, planograma, posicao, planogramaProduto,
                inventario, inventarioItem, transferencia, recompensa, gerente, convite);
    }

    private String criar(User admin, MockHttpServletRequestBuilder requisicao, String corpo) throws Exception {
        if (corpo != null) json(requisicao, corpo);
        MvcResult resultado = mvc.perform(requisicao.header(HttpHeaders.AUTHORIZATION, bearer(admin))).andReturn();
        String resposta = resultado.getResponse().getContentAsString();
        assertThat(resultado.getResponse().getStatus())
                .as("cenário: %s %s falhou; corpo: %s", resultado.getRequest().getMethod(),
                        resultado.getRequest().getRequestURI(), resposta)
                .isBetween(200, 299);
        return resposta;
    }

    private static String id(String json, String caminho) {
        return JsonPath.read(json, caminho);
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    private static Rota rota(String nome, Function<Dados, MockHttpServletRequestBuilder> requisicao) {
        return new Rota(nome, requisicao);
    }

    /** Executa a requisição e normaliza a resposta, sem campos que dependem da URL ou do instante. */
    private Resposta executar(MockHttpServletRequestBuilder requisicao, User usuario) throws Exception {
        MvcResult resultado;
        try {
            resultado = mvc.perform(requisicao.header(HttpHeaders.AUTHORIZATION, bearer(usuario))).andReturn();
        } catch (ServletException naoTratada) {
            Throwable causa = naoTratada.getCause() == null ? naoTratada : naoTratada.getCause();
            return new Resposta(500, causa.getClass().getName() + ": " + causa.getMessage());
        }
        String corpo = resultado.getResponse().getContentAsString();
        try {
            JsonNode no = json.readTree(corpo);
            if (no instanceof ObjectNode objeto) objeto.remove(List.of("instance", "path", "timestamp"));
            corpo = no == null ? corpo : no.toString();
        } catch (Exception naoJson) {
            // Corpo vazio ou texto puro: compara como veio.
        }
        return new Resposta(resultado.getResponse().getStatus(), corpo);
    }

    private static String uuid() {
        return UUID.randomUUID().toString();
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder requisicao, String corpo) {
        return requisicao.contentType(MediaType.APPLICATION_JSON).content(corpo);
    }

    private static String promocao(String nome, String produto) {
        return """
                {"nome":"%s","abrangencia":"EMPRESA","tipo":"PERCENTUAL","valor":10,
                 "inicio":"%s","fim":"%s","ativo":true,"produtoIds":["%s"]}"""
                .formatted(nome, inicio(), fim(), produto);
    }

    private static String recompensa(String nome) {
        return """
                {"nome":"%s","tipoDesconto":"PERCENTUAL","valorDesconto":10,"custoPontos":500,
                 "valorMinimoCompra":0,"validadeDias":30,"ativo":true}""".formatted(nome);
    }

    private static Instant inicio() {
        return Instant.now().minus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
    }

    private static Instant fim() {
        return Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
    }
}
