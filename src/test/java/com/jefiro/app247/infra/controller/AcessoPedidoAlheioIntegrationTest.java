package com.jefiro.app247.infra.controller;

import com.jefiro.app247.domain.model.Carrinho;
import com.jefiro.app247.domain.model.Condominio;
import com.jefiro.app247.domain.model.Empresa;
import com.jefiro.app247.domain.model.Order;
import com.jefiro.app247.domain.model.appclient.AppClienteConfig;
import com.jefiro.app247.domain.model.auth.RoleUser;
import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.domain.model.enum_type.OriginRequest;
import com.jefiro.app247.domain.model.enum_type.TerminalLifecycleState;
import com.jefiro.app247.domain.model.enum_type.TerminalStatus;
import com.jefiro.app247.domain.model.enum_type.order.OrderStatus;
import com.jefiro.app247.domain.model.terminal.Terminal;
import com.jefiro.app247.infra.repository.AppClienteConfigRepository;
import com.jefiro.app247.infra.repository.CarrinhoRepository;
import com.jefiro.app247.infra.repository.CondominioRepository;
import com.jefiro.app247.infra.repository.EmpresaRepository;
import com.jefiro.app247.infra.repository.OrderRepository;
import com.jefiro.app247.infra.repository.TerminalRepository;
import com.jefiro.app247.infra.repository.UserRepository;
import com.jefiro.app247.infra.service.EmpresaContext;
import com.jefiro.app247.infra.service.MercadoPagoCobrancaService;
import com.jefiro.app247.infra.service.MercadoPagoOrderQueryService;
import com.jefiro.app247.infra.service.TerminalRequestAuthorizationService;
import com.jefiro.app247.infra.service.TokenService;
import com.jefiro.app247.infra.service.comprovante.ComprovanteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Trocar o ID do pedido na URL não pode dar acesso ao pedido de outra pessoa, de outra empresa
 * ou de outro Terminal. Cada recusa tem um controle positivo: o dono do pedido consegue acessá-lo,
 * então o 404 vem da checagem de posse, não de um setup quebrado.
 */
// open-in-view fica no padrão (true), como em produção: GET /order serializa relações lazy.
@SpringBootTest(properties = {
        "spring.task.scheduling.enabled=false",
        "payment.reconciliation.startup.enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AcessoPedidoAlheioIntegrationTest {
    private static final AtomicLong CPF_SEQUENCE = new AtomicLong(30000000000L);

    @Autowired MockMvc mvc;
    @Autowired TokenService tokens;
    @Autowired EmpresaRepository empresas;
    @Autowired CondominioRepository condominios;
    @Autowired UserRepository users;
    @Autowired TerminalRepository terminals;
    @Autowired CarrinhoRepository carrinhos;
    @Autowired OrderRepository orders;
    @Autowired TerminalRequestAuthorizationService terminalAuthorization;
    @Autowired AppClienteConfigRepository appConfigs;

    @MockitoBean StringRedisTemplate redis;
    @MockitoBean RedisTemplate<String, Object> redisTemplate;
    @MockitoBean ComprovanteService comprovantes;
    @MockitoBean MercadoPagoCobrancaService mercadoPago;
    @MockitoBean MercadoPagoOrderQueryService mercadoPagoQuery;

    private Terminal terminalA;
    private Terminal terminalA2;
    private String clienteA;
    private String vizinhoA;
    private String clienteOutroCondominio;
    private String clienteEmpresaB;
    private String adminA;
    private String adminB;
    private String credencialTerminalA;
    private Order pedidoDoClienteA;
    private Order pedidoDoTerminalA2;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        ListOperations<String, Object> lists = mock(ListOperations.class);
        when(redisTemplate.opsForList()).thenReturn(lists);

        Empresa empresaA = empresa("A");
        Empresa empresaB = empresa("B");
        // Suporte ligado: senão a rota recusa com SUPPORT_DISABLED antes de olhar o pedido.
        suporteLigado(empresaA);
        suporteLigado(empresaB);
        Condominio condominioA = condominio(empresaA, "A");
        Condominio condominioA2 = condominio(empresaA, "A2");
        Condominio condominioB = condominio(empresaB, "B");
        terminalA = terminal(condominioA, "A");
        terminalA2 = terminal(condominioA, "A2");
        terminal(condominioB, "B");

        User donoDoPedido = user(empresaA, condominioA, RoleUser.USER);
        clienteA = bearer(donoDoPedido);
        vizinhoA = bearer(user(empresaA, condominioA, RoleUser.USER));
        clienteOutroCondominio = bearer(user(empresaA, condominioA2, RoleUser.USER));
        clienteEmpresaB = bearer(user(empresaB, condominioB, RoleUser.USER));
        adminA = bearer(user(empresaA, null, RoleUser.ADMIN));
        adminB = bearer(user(empresaB, null, RoleUser.ADMIN));

        pedidoDoClienteA = pedido(terminalA, donoDoPedido, OrderStatus.PROCESSED);
        pedidoDoTerminalA2 = pedido(terminalA2, null, OrderStatus.PENDING);

        EmpresaContext.set(empresaA.getId());
        try {
            credencialTerminalA = terminalAuthorization.provision(terminalA.getIdTerminal()).credential();
        } finally {
            EmpresaContext.clear();
        }
    }

    // --- App Cliente ----------------------------------------------------------------------------

    @Test
    void donoDoPedidoAcessaACompra() throws Exception {
        mvc.perform(get("/app-cliente/compras/{id}", pedidoDoClienteA.getIdOrder())
                        .header(HttpHeaders.AUTHORIZATION, clienteA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(pedidoDoClienteA.getIdOrder()));
    }

    @Test
    void outroClienteNaoAcessaACompraPorNenhumaRota() throws Exception {
        for (String intruso : List.of(vizinhoA, clienteOutroCondominio, clienteEmpresaB)) {
            for (MockHttpServletRequestBuilder rota : rotasDaCompra(pedidoDoClienteA.getIdOrder())) {
                mvc.perform(rota.header(HttpHeaders.AUTHORIZATION, intruso))
                        .andExpect(status().isNotFound())
                        .andExpect(jsonPath("$.code").value("PURCHASE_NOT_FOUND"));
            }
        }
        verifyNoInteractions(comprovantes);
    }

    @Test
    void idDeCompraInexistenteTemAMesmaRespostaQueCompraAlheia() throws Exception {
        mvc.perform(get("/app-cliente/compras/{id}", UUID.randomUUID().toString())
                        .header(HttpHeaders.AUTHORIZATION, vizinhoA))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PURCHASE_NOT_FOUND"));
    }

    // --- Painel admin ---------------------------------------------------------------------------

    @Test
    void adminDaEmpresaDoPedidoVeAVenda() throws Exception {
        mvc.perform(get("/admin/sales/{id}", pedidoDoClienteA.getIdOrder())
                        .header(HttpHeaders.AUTHORIZATION, adminA))
                .andExpect(status().isOk());
    }

    @Test
    void adminDeOutraEmpresaNaoVeNemReembolsaNemEnviaComprovante() throws Exception {
        String id = pedidoDoClienteA.getIdOrder();
        List<MockHttpServletRequestBuilder> rotas = List.of(
                get("/admin/sales/{id}", id),
                post("/admin/sales/{id}/comprovante", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tipoEnvio\":\"EMAIL\",\"destinatario\":\"intruso@example.test\"}"),
                post("/admin/orders/{id}/refund", id));
        for (MockHttpServletRequestBuilder rota : rotas) {
            mvc.perform(rota.header(HttpHeaders.AUTHORIZATION, adminB))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("PURCHASE_NOT_FOUND"));
        }
        verifyNoInteractions(mercadoPago, comprovantes);
        assertThat(orders.findById(id).orElseThrow().getStatus()).isEqualTo(OrderStatus.PROCESSED);
    }

    // --- Terminal -------------------------------------------------------------------------------

    @Test
    void terminalNaoConsultaNemCancelaPedidoDeOutroTerminal() throws Exception {
        String alheio = pedidoDoTerminalA2.getIdOrder();

        // Controle: a credencial funciona para o próprio Terminal.
        mvc.perform(get("/order").param("carrinho_id", pedidoDoClienteA.getIdOrder())
                        .header("X-Terminal-Token", credencialTerminalA))
                .andExpect(status().isOk());

        // Mesmo Terminal na credencial e no parâmetro, pedido de outro Terminal: 404.
        mvc.perform(get("/order/{id}/status", alheio).param("terminalId", terminalA.getIdTerminal())
                        .header("X-Terminal-Token", credencialTerminalA))
                .andExpect(status().isNotFound());
        mvc.perform(post("/pagamento/terminal/order/{id}/cancelamento", alheio).param("terminalId", terminalA.getIdTerminal())
                        .header("X-Terminal-Token", credencialTerminalA))
                .andExpect(status().isNotFound());

        // Trocar também o terminalId para o dono do pedido: a credencial não confere, 403.
        mvc.perform(get("/order/{id}/status", alheio).param("terminalId", terminalA2.getIdTerminal())
                        .header("X-Terminal-Token", credencialTerminalA))
                .andExpect(status().isForbidden());
        mvc.perform(post("/pagamento/terminal/order/{id}/cancelamento", alheio).param("terminalId", terminalA2.getIdTerminal())
                        .header("X-Terminal-Token", credencialTerminalA))
                .andExpect(status().isForbidden());

        verifyNoInteractions(mercadoPago, mercadoPagoQuery);
        assertThat(orders.findById(alheio).orElseThrow().getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    // --- Helpers --------------------------------------------------------------------------------

    private static List<MockHttpServletRequestBuilder> rotasDaCompra(String id) {
        return List.of(
                get("/app-cliente/compras/{id}", id),
                get("/app-cliente/compras/{id}/comprovante", id),
                get("/app-cliente/compras/{id}/comprovante/dados", id),
                post("/app-cliente/compras/{id}/comprovante/envios", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"canal\":\"EMAIL\",\"destinatario\":\"intruso@example.test\"}"),
                post("/app-cliente/compras/{id}/suporte", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoria\":\"PAYMENT_PROBLEM\",\"mensagem\":\"Ajuda\"}"));
    }

    private Empresa empresa(String nome) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return empresas.saveAndFlush(Empresa.builder().razaoSocial("Empresa " + nome + " " + suffix)
                .nomeFantasia("Empresa " + nome).cnpj(UUID.randomUUID().toString().substring(0, 18))
                .email(suffix + "@empresa.test").ativo(true).build());
    }

    private void suporteLigado(Empresa empresa) {
        AppClienteConfig config = AppClienteConfig.defaults(empresa);
        config.setSuporte(true);
        config.synchronizeDerivedFlags();
        appConfigs.saveAndFlush(config);
    }

    private Condominio condominio(Empresa empresa, String nome) {
        Condominio value = new Condominio();
        value.setEmpresa(empresa);
        value.setNome("Condomínio " + nome);
        value.setAtivo(true);
        return condominios.saveAndFlush(value);
    }

    private Terminal terminal(Condominio condominio, String nome) {
        Terminal value = new Terminal();
        value.setCondominio(condominio);
        value.setNome("Terminal " + nome);
        value.setCodigo("terminal-" + nome + "-" + UUID.randomUUID());
        value.setAtivo(true);
        value.setStatus(TerminalStatus.ONLINE);
        value.setLifecycleState(TerminalLifecycleState.ACTIVE);
        return terminals.saveAndFlush(value);
    }

    private User user(Empresa empresa, Condominio condominio, RoleUser role) {
        return users.saveAndFlush(User.builder().empresa(empresa).condominio(condominio).nome("Pessoa")
                .email(UUID.randomUUID() + "@pessoa.test").senha("{noop}senha")
                .cpf(Long.toString(CPF_SEQUENCE.getAndIncrement())).ativo(true).emailVerificado(true)
                .role(role).build());
    }

    private String bearer(User user) {
        return "Bearer " + tokens.generateToken(user);
    }

    private Order pedido(Terminal terminal, User user, OrderStatus status) {
        Carrinho cart = new Carrinho();
        cart.setTerminal(terminal);
        cart.setSubtotal(BigDecimal.TEN);
        cart = carrinhos.saveAndFlush(cart);

        Order order = new Order(cart, user);
        order.setStatus(status);
        order.setOriginRequest(OriginRequest.TERMINAL);
        order.setSubtotal(BigDecimal.TEN);
        order.setSubtotalPosPromocoes(BigDecimal.TEN);
        order.setDescontoPromocoes(BigDecimal.ZERO);
        order.setDescontoCupom(BigDecimal.ZERO);
        order.setDesconto(BigDecimal.ZERO);
        order.setTotalCalculado(BigDecimal.TEN);
        order.setTotalCobrado(BigDecimal.TEN);
        if (status == OrderStatus.PROCESSED) {
            order.setPaidAt(Instant.now());
        }
        return orders.saveAndFlush(order);
    }
}
