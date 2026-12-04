package com.jefiro.app247.infra.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jefiro.app247.domain.model.AuditLog;
import com.jefiro.app247.domain.model.Condominio;
import com.jefiro.app247.domain.model.Empresa;
import com.jefiro.app247.domain.model.auth.RoleUser;
import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.domain.model.enum_type.TerminalLifecycleState;
import com.jefiro.app247.domain.model.enum_type.TerminalStatus;
import com.jefiro.app247.domain.model.terminal.Terminal;
import com.jefiro.app247.infra.repository.AuditLogRepository;
import com.jefiro.app247.infra.repository.CondominioRepository;
import com.jefiro.app247.infra.repository.EmpresaRepository;
import com.jefiro.app247.infra.repository.TerminalRepository;
import com.jefiro.app247.infra.repository.UserRepository;
import com.jefiro.app247.infra.service.TokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Painel do dono da plataforma: HTTP -> Security -> services reais -> JPA -> MySQL/Flyway. */
@SpringBootTest(webEnvironment = WebEnvironment.MOCK, properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "spring.jpa.open-in-view=false",
        "spring.task.scheduling.enabled=false",
        "app247.workers.enabled=false",
        "payment.reconciliation.startup.enabled=false",
        "terminal.telemetry.offline-check-delay-ms=3600000"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
class PlataformaIntegrationTest {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4.4")
            .withDatabaseName("app247_plataforma_test")
            .withUsername("app247")
            .withPassword("app247");

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.datasource.driver-class-name", MYSQL::getDriverClassName);
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.MySQLDialect");
    }

    private static final AtomicLong SEQUENCE = new AtomicLong(40000000000L);

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TokenService tokens;
    @Autowired EmpresaRepository empresas;
    @Autowired CondominioRepository condominios;
    @Autowired UserRepository users;
    @Autowired TerminalRepository terminals;
    @Autowired AuditLogRepository auditLogs;
    @MockitoBean StringRedisTemplate redis;

    private String marca;
    private Empresa empresaA;
    private Empresa empresaB;
    private Condominio condominioA;
    private User adminA;
    private User clienteA;
    private User adminB;
    private User dono;
    private Terminal terminalA;

    @BeforeEach
    void setUp() {
        long sequence = SEQUENCE.getAndAdd(20);
        marca = "Plat" + sequence;
        empresaA = empresa(marca + " Alfa", sequence);
        empresaB = empresa(marca + " Beta", sequence + 1);
        condominioA = condominio(empresaA, "Condomínio A");
        Condominio condominioB = condominio(empresaB, "Condomínio B");
        adminA = user(empresaA, condominioA, RoleUser.ADMIN, sequence + 2);
        clienteA = user(empresaA, condominioA, RoleUser.USER, sequence + 3);
        adminB = user(empresaB, condominioB, RoleUser.ADMIN, sequence + 4);
        dono = user(null, null, RoleUser.PLATAFORMA, sequence + 5);
        terminalA = terminal(condominioA, "A" + sequence, Instant.now());
        terminal(condominioA, "A2" + sequence, null);
    }

    @Test
    void somenteDonoDaPlataformaAcessaEleNaoAcessaRotasDeTenant() throws Exception {
        mvc.perform(get("/plataforma/resumo")).andExpect(status().isUnauthorized());
        for (User outro : List.of(adminA, clienteA, adminB)) {
            mvc.perform(get("/plataforma/resumo").header(HttpHeaders.AUTHORIZATION, bearer(outro)))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get("/plataforma/resumo").header(HttpHeaders.AUTHORIZATION, bearer(dono)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.empresas.total").isNumber())
                .andExpect(jsonPath("$.terminais.ativos").isNumber())
                .andExpect(jsonPath("$.vendasHoje.quantidade").isNumber());

        mvc.perform(get("/admin/dashboard").header(HttpHeaders.AUTHORIZATION, bearer(dono)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/app-cliente/bootstrap").header(HttpHeaders.AUTHORIZATION, bearer(dono)))
                .andExpect(status().isForbidden());
    }

    @Test
    void papelPlataformaVinculadoAEmpresaEhRecusado() throws Exception {
        User vinculado = user(empresaA, condominioA, RoleUser.PLATAFORMA, SEQUENCE.getAndIncrement());
        mvc.perform(get("/plataforma/resumo").header(HttpHeaders.AUTHORIZATION, bearer(vinculado)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMPANY_NOT_FOUND"));
    }

    @Test
    void listaEmpresasDeTodosOsTenantsComMetricas() throws Exception {
        JsonNode page = getJson("/plataforma/empresas?busca=" + marca + "&sort=nomeFantasia");
        assertThat(page.get("content")).hasSize(2);
        JsonNode alfa = page.get("content").get(0);
        assertThat(alfa.get("id").asText()).isEqualTo(empresaA.getId());
        assertThat(alfa.get("condominios").asLong()).isEqualTo(1);
        assertThat(alfa.get("terminaisAtivos").asLong()).isEqualTo(2);
        assertThat(alfa.get("terminaisOnline").asLong()).isEqualTo(1);
        assertThat(alfa.get("usuarios").asLong()).isEqualTo(2);
        assertThat(page.get("content").get(1).get("id").asText()).isEqualTo(empresaB.getId());

        JsonNode detalhe = getJson("/plataforma/empresas/" + empresaA.getId());
        assertThat(detalhe.get("condominios").get(0).get("terminais").asLong()).isEqualTo(2);
        assertThat(detalhe.get("terminais")).hasSize(2);

        mvc.perform(get("/plataforma/empresas/inexistente").header(HttpHeaders.AUTHORIZATION, bearer(dono)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMPANY_NOT_FOUND"));
        mvc.perform(get("/plataforma/empresas?sort=cnpjSecreto").header(HttpHeaders.AUTHORIZATION, bearer(dono)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void usuariosSaemComCpfMascarado() throws Exception {
        JsonNode page = getJson("/plataforma/usuarios?empresaId=" + empresaA.getId());
        assertThat(page.get("content")).hasSize(2);
        String cpf = adminA.getCpf();
        JsonNode admin = null;
        for (JsonNode node : page.get("content")) {
            if (node.get("id").asText().equals(adminA.getIdUser())) admin = node;
            assertThat(node.has("cpf")).isFalse();
            assertThat(node.has("senha")).isFalse();
            assertThat(node.get("cpfMascarado").asText()).doesNotContain(cpf);
        }
        assertThat(admin).isNotNull();
        assertThat(admin.get("cpfMascarado").asText())
                .isEqualTo("***." + cpf.substring(3, 6) + "." + cpf.substring(6, 9) + "-**");
    }

    @Test
    void suspenderEmpresaBloqueiaOTenantEReativarDevolveOAcesso() throws Exception {
        mvc.perform(get("/admin/dashboard").header(HttpHeaders.AUTHORIZATION, bearer(adminA)))
                .andExpect(status().isOk());

        alterarStatus("/plataforma/empresas/" + empresaA.getId() + "/status", false, "Inadimplência contratual")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.empresa.ativo").value(false));

        mvc.perform(get("/admin/dashboard").header(HttpHeaders.AUTHORIZATION, bearer(adminA)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMPANY_DISABLED"));
        mvc.perform(get("/admin/dashboard").header(HttpHeaders.AUTHORIZATION, bearer(adminB)))
                .andExpect(status().isOk());

        AuditLog audit = auditLogs.findAllByEmpresaIdOrderByCreatedAtDesc(empresaA.getId(), PageRequest.of(0, 1))
                .getContent().get(0);
        assertThat(audit.getAction()).isEqualTo("PLATFORM_COMPANY_SUSPENDED");
        assertThat(audit.getActorType()).isEqualTo("PLATFORM");
        assertThat(audit.getMetadata()).contains("Inadimplência contratual").contains(dono.getIdUser());

        alterarStatus("/plataforma/empresas/" + empresaA.getId() + "/status", true, "Pagamento regularizado")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.empresa.ativo").value(true));
        mvc.perform(get("/admin/dashboard").header(HttpHeaders.AUTHORIZATION, bearer(adminA)))
                .andExpect(status().isOk());

        JsonNode atividade = getJson("/plataforma/atividade?size=100");
        assertThat(atividade.get("content").findValuesAsText("empresaId")).contains(empresaA.getId());
        assertThat(atividade.get("content").findValuesAsText("action"))
                .contains("PLATFORM_COMPANY_SUSPENDED", "PLATFORM_COMPANY_REACTIVATED");
    }

    @Test
    void empresaEncerradaNaoPodeSerReativada() throws Exception {
        empresaB.setAtivo(false);
        empresaB.setEncerradaEm(Instant.now());
        empresas.saveAndFlush(empresaB);

        alterarStatus("/plataforma/empresas/" + empresaB.getId() + "/status", true, "Tentativa de reabrir")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COMPANY_CLOSED"));
        assertThat(empresas.findById(empresaB.getId()).orElseThrow().getAtivo()).isFalse();
    }

    @Test
    void suspenderUsuarioBloqueiaOTokenDeleMasNaoAContaDaPlataforma() throws Exception {
        alterarStatus("/plataforma/usuarios/" + adminA.getIdUser() + "/status", false, "Conta comprometida")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ativo").value(false));
        mvc.perform(get("/admin/dashboard").header(HttpHeaders.AUTHORIZATION, bearer(adminA)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("USER_DISABLED"));

        alterarStatus("/plataforma/usuarios/" + dono.getIdUser() + "/status", false, "Auto bloqueio")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PLATFORM_USER_PROTECTED"));
        assertThat(users.findById(dono.getIdUser()).orElseThrow().getAtivo()).isTrue();
    }

    @Test
    void suspenderTerminalDesligaOFlagEAudita() throws Exception {
        alterarStatus("/plataforma/terminais/" + terminalA.getIdTerminal() + "/status", false, "Equipamento furtado")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ativo").value(false))
                .andExpect(jsonPath("$.online").value(false));
        assertThat(terminals.findById(terminalA.getIdTerminal()).orElseThrow().getAtivo()).isFalse();

        AuditLog audit = auditLogs.findAllByEmpresaIdOrderByCreatedAtDesc(empresaA.getId(), PageRequest.of(0, 1))
                .getContent().get(0);
        assertThat(audit.getAction()).isEqualTo("PLATFORM_TERMINAL_SUSPENDED");
        assertThat(audit.getEntityId()).isEqualTo(terminalA.getIdTerminal());

        JsonNode inativos = getJson("/plataforma/terminais?empresaId=" + empresaA.getId() + "&ativo=false");
        assertThat(inativos.get("content").findValuesAsText("id")).containsExactly(terminalA.getIdTerminal());
    }

    @Test
    void acaoSemMotivoEhRejeitada() throws Exception {
        mvc.perform(patch("/plataforma/empresas/" + empresaA.getId() + "/status")
                        .header(HttpHeaders.AUTHORIZATION, bearer(dono))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ativo\":false}"))
                .andExpect(status().isBadRequest());
        assertThat(empresas.findById(empresaA.getId()).orElseThrow().getAtivo()).isTrue();
    }

    private org.springframework.test.web.servlet.ResultActions alterarStatus(String path, boolean ativo, String motivo)
            throws Exception {
        return mvc.perform(patch(path)
                .header(HttpHeaders.AUTHORIZATION, bearer(dono))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("ativo", ativo, "motivo", motivo))));
    }

    private JsonNode getJson(String path) throws Exception {
        String body = mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer(dono)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private Empresa empresa(String name, long sequence) {
        String cnpj = String.format("%014d", sequence % 100_000_000_000_000L);
        return empresas.saveAndFlush(Empresa.builder().razaoSocial(name).nomeFantasia(name).cnpj(cnpj)
                .email(sequence + "@empresa.test").ativo(true).build());
    }

    private Condominio condominio(Empresa empresa, String name) {
        Condominio condominio = new Condominio();
        condominio.setEmpresa(empresa);
        condominio.setNome(name);
        condominio.setAtivo(true);
        return condominios.saveAndFlush(condominio);
    }

    private User user(Empresa empresa, Condominio condominio, RoleUser role, long sequence) {
        String cpf = String.format("%011d", sequence % 100_000_000_000L);
        return users.saveAndFlush(User.builder().empresa(empresa).condominio(condominio).nome(role.name())
                .email(sequence + "@user.test").senha("{noop}senha").cpf(cpf).ativo(true)
                .emailVerificado(false).role(role).build());
    }

    private Terminal terminal(Condominio condominio, String suffix, Instant lastPing) {
        Terminal terminal = new Terminal();
        terminal.setCondominio(condominio);
        terminal.setNome("Terminal " + suffix);
        terminal.setCodigo("terminal-" + suffix);
        terminal.setAtivo(true);
        terminal.setStatus(TerminalStatus.OFFLINE);
        terminal.setLifecycleState(TerminalLifecycleState.ACTIVE);
        terminal.setLastPing(lastPing);
        return terminals.saveAndFlush(terminal);
    }

    private String bearer(User user) {
        return "Bearer " + tokens.generateToken(user);
    }
}
