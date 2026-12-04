package com.jefiro.app247.infra.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jefiro.app247.domain.model.Condominio;
import com.jefiro.app247.domain.model.ConviteEquipe;
import com.jefiro.app247.domain.model.Empresa;
import com.jefiro.app247.domain.model.auth.RoleUser;
import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.domain.model.dto.equipe.ConviteEquipeEmailRequest;
import com.jefiro.app247.infra.repository.CondominioRepository;
import com.jefiro.app247.infra.repository.ConviteEquipeRepository;
import com.jefiro.app247.infra.repository.EmpresaRepository;
import com.jefiro.app247.infra.repository.UserRepository;
import com.jefiro.app247.infra.service.ConviteEquipeEmailService;
import com.jefiro.app247.infra.service.SecurityRateLimiter;
import com.jefiro.app247.infra.service.TokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Convite de funcionário: HTTP -> Security -> EquipeService real -> JPA -> MySQL/Flyway (V32). */
@SpringBootTest(webEnvironment = WebEnvironment.MOCK, properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "spring.jpa.open-in-view=false",
        "spring.task.scheduling.enabled=false",
        "app247.workers.enabled=false",
        "payment.reconciliation.startup.enabled=false",
        "terminal.telemetry.offline-check-delay-ms=3600000",
        "app247.equipe.convite-url=https://admin.test/convite-equipe"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
class EquipeIntegrationTest {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4.4")
            .withDatabaseName("app247_equipe_test")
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

    private static final AtomicLong SEQUENCE = new AtomicLong(50000000000L);
    private static final String SENHA = "SenhaForte123";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TokenService tokens;
    @Autowired PasswordEncoder passwords;
    @Autowired EmpresaRepository empresas;
    @Autowired CondominioRepository condominios;
    @Autowired UserRepository users;
    @Autowired ConviteEquipeRepository convites;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean StringRedisTemplate stringRedis;
    @MockitoBean(name = "redisTemplate") RedisTemplate<String, Object> redisTemplate;
    @MockitoBean SecurityRateLimiter rateLimiter;

    private ListOperations<String, Object> listOps;
    private long sequence;
    private Empresa empresaA;
    private Empresa empresaB;
    private Condominio condominioA;
    private User adminA;
    private User gerenteA;
    private User adminB;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        listOps = org.mockito.Mockito.mock(ListOperations.class);
        when(redisTemplate.opsForList()).thenReturn(listOps);
        when(rateLimiter.tryAcquire(anyString(), anyString(), anyLong(), any())).thenReturn(true);
        when(rateLimiter.isExhausted(anyString(), anyString(), anyLong())).thenReturn(false);

        sequence = SEQUENCE.getAndAdd(40);
        empresaA = empresa("Equipe A " + sequence, sequence);
        empresaB = empresa("Equipe B " + sequence, sequence + 1);
        condominioA = condominio(empresaA);
        adminA = user(empresaA, RoleUser.ADMIN, sequence + 2);
        gerenteA = user(empresaA, RoleUser.GERENTE, sequence + 3);
        adminB = user(empresaB, RoleUser.ADMIN, sequence + 4);
    }

    @Test
    void adminConvidaENovoFuncionarioCriaContaEEntraNoPainel() throws Exception {
        String email = "novo" + sequence + "@func.test";
        JsonNode convite = convidar(adminA, "Maria", email, "GERENTE")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.papel").value("GERENTE"))
                .andReturn().getResponse().getContentAsString().transform(this::readTree);
        String token = convite.get("token").asText();
        assertThat(convite.get("link").asText()).isEqualTo("https://admin.test/convite-equipe?token=" + token);

        ConviteEquipe salvo = convites.findById(convite.get("id").asText()).orElseThrow();
        assertThat(salvo.getTokenHash()).hasSize(64).isNotEqualTo(token);

        ArgumentCaptor<Object> emailCaptor = ArgumentCaptor.forClass(Object.class);
        verify(listOps, atLeastOnce()).leftPush(eq(ConviteEquipeEmailService.QUEUE), emailCaptor.capture());
        ConviteEquipeEmailRequest enviado = (ConviteEquipeEmailRequest) emailCaptor.getValue();
        assertThat(enviado.email()).isEqualTo(email);
        assertThat(enviado.token()).isEqualTo(token);

        mvc.perform(post("/auth/convite-equipe/consultar").contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("token", token))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.empresaNome").value(empresaA.getNomeFantasia()))
                .andExpect(jsonPath("$.emailMascarado").value("n***@func.test"))
                .andExpect(jsonPath("$.papel").value("GERENTE"));

        String cpf = cpfValido(sequence + 10);
        JsonNode aceite = aceitar(token, cpf, SENHA).andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("GERENTE"))
                .andReturn().getResponse().getContentAsString().transform(this::readTree);

        User criado = users.getByCpf(cpf).orElseThrow();
        assertThat(criado.getEmail()).isEqualTo(email);
        assertThat(criado.getEmailVerificado()).isTrue();
        assertThat(users.findByIdWithTenant(criado.getIdUser()).orElseThrow().getEmpresa().getId())
                .isEqualTo(empresaA.getId());

        mvc.perform(get("/admin/dashboard").header(HttpHeaders.AUTHORIZATION, "Bearer " + aceite.get("token").asText()))
                .andExpect(status().isOk());
        mvc.perform(post("/auth/login/admin").contentType(MediaType.APPLICATION_JSON)
                        .content(body(Map.of("cpf", cpf, "senha", SENHA))))
                .andExpect(status().isOk());

        // Uso único.
        aceitar(token, cpfValido(sequence + 11), SENHA)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("STAFF_INVITATION_INVALID"));
    }

    @Test
    void somenteAdminConvidaEGerenteSoLista() throws Exception {
        convidar(gerenteA, "Joao", "j" + sequence + "@func.test", "GERENTE")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STAFF_MANAGEMENT_FORBIDDEN"));
        mvc.perform(get("/admin/equipe/convites").header(HttpHeaders.AUTHORIZATION, bearer(gerenteA)))
                .andExpect(status().isForbidden());

        JsonNode membros = readTree(mvc.perform(get("/admin/equipe").header(HttpHeaders.AUTHORIZATION, bearer(gerenteA)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(membros.findValuesAsText("id")).containsExactlyInAnyOrder(adminA.getIdUser(), gerenteA.getIdUser());

        User cliente = user(empresaA, RoleUser.USER, sequence + 5);
        mvc.perform(get("/admin/equipe").header(HttpHeaders.AUTHORIZATION, bearer(cliente)))
                .andExpect(status().isForbidden());
        convidar(adminA, "X", "x" + sequence + "@func.test", "USER")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("STAFF_ROLE_INVALID"));
    }

    @Test
    void contaExistenteDoAppClienteExigeSenhaAtualEEhPromovida() throws Exception {
        User global = user(null, RoleUser.USER, sequence + 6);
        String token = tokenDoConvite(adminA, "Cliente", "outro" + sequence + "@func.test", "ADMIN");

        aceitar(token, global.getCpf(), "senhaErrada123").andExpect(status().isUnauthorized());
        assertThat(users.findByIdWithTenant(global.getIdUser()).orElseThrow().getEmpresa()).isNull();

        aceitar(token, global.getCpf(), SENHA).andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("ADMIN"));
        User promovido = users.findByIdWithTenant(global.getIdUser()).orElseThrow();
        assertThat(promovido.getRole()).isEqualTo(RoleUser.ADMIN);
        assertThat(promovido.getEmpresa().getId()).isEqualTo(empresaA.getId());
        assertThat(promovido.getEmail()).isEqualTo(global.getEmail());
    }

    @Test
    void contaDeOutraEmpresaNaoEntra() throws Exception {
        String token = tokenDoConvite(adminA, "Intruso", "intruso" + sequence + "@func.test", "GERENTE");
        aceitar(token, adminB.getCpf(), SENHA)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STAFF_ACCOUNT_OTHER_COMPANY"));
        assertThat(users.findByIdWithTenant(adminB.getIdUser()).orElseThrow().getEmpresa().getId())
                .isEqualTo(empresaB.getId());
    }

    @Test
    void revogadoExpiradoOuSubstituidoNaoValem() throws Exception {
        String email = "rev" + sequence + "@func.test";
        String primeiro = tokenDoConvite(adminA, "Rev", email, "GERENTE");
        String segundo = tokenDoConvite(adminA, "Rev", email, "GERENTE");
        consultar(primeiro).andExpect(status().isNotFound());
        consultar(segundo).andExpect(status().isOk());

        String conviteId = convites.findPendentes(empresaA.getId(), java.time.Instant.now()).stream()
                .filter(c -> c.getEmail().equals(email)).findFirst().orElseThrow().getId();
        mvc.perform(delete("/admin/equipe/convites/" + conviteId).header(HttpHeaders.AUTHORIZATION, bearer(adminB)))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/admin/equipe/convites/" + conviteId).header(HttpHeaders.AUTHORIZATION, bearer(adminA)))
                .andExpect(status().isNoContent());
        consultar(segundo).andExpect(status().isNotFound());

        String expirado = tokenDoConvite(adminA, "Exp", "exp" + sequence + "@func.test", "GERENTE");
        jdbc.update("update convite_equipe set expires_at = ? where email = ?",
                java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(60)), "exp" + sequence + "@func.test");
        aceitar(expirado, cpfValido(sequence + 12), SENHA).andExpect(status().isNotFound());
    }

    @Test
    void adminAlteraPapelEAtivoComRegrasDeTenantEAutoalteracao() throws Exception {
        User outroAdmin = user(empresaA, RoleUser.ADMIN, sequence + 7);
        atualizar(adminA, outroAdmin, Map.of("papel", "GERENTE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.papel").value("GERENTE"));
        atualizar(adminA, gerenteA, Map.of("ativo", false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ativo").value(false));
        mvc.perform(get("/admin/dashboard").header(HttpHeaders.AUTHORIZATION, bearer(gerenteA)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("USER_DISABLED"));

        atualizar(adminA, adminA, Map.of("papel", "GERENTE"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STAFF_SELF_CHANGE"));
        atualizar(adminB, outroAdmin, Map.of("ativo", false))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("STAFF_MEMBER_NOT_FOUND"));
        atualizar(adminA, outroAdmin, Map.of("papel", "USER"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("STAFF_ROLE_INVALID"));
    }

    // ---------------------------------------------------------------- helpers

    private ResultActions convidar(User actor, String nome, String email, String papel) throws Exception {
        return mvc.perform(post("/admin/equipe/convites").header(HttpHeaders.AUTHORIZATION, bearer(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("nome", nome, "email", email, "papel", papel))));
    }

    private String tokenDoConvite(User actor, String nome, String email, String papel) throws Exception {
        String response = convidar(actor, nome, email, papel).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return readTree(response).get("token").asText();
    }

    private ResultActions consultar(String token) throws Exception {
        return mvc.perform(post("/auth/convite-equipe/consultar").contentType(MediaType.APPLICATION_JSON)
                .content(body(Map.of("token", token))));
    }

    private ResultActions aceitar(String token, String cpf, String senha) throws Exception {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("token", token);
        request.put("cpf", cpf);
        request.put("senha", senha);
        return mvc.perform(post("/auth/convite-equipe/aceitar").contentType(MediaType.APPLICATION_JSON)
                .content(body(request)));
    }

    private ResultActions atualizar(User actor, User alvo, Map<String, Object> request) throws Exception {
        return mvc.perform(patch("/admin/equipe/" + alvo.getIdUser()).header(HttpHeaders.AUTHORIZATION, bearer(actor))
                .contentType(MediaType.APPLICATION_JSON).content(body(request)));
    }

    private String body(Object value) throws Exception {
        return json.writeValueAsString(value);
    }

    private JsonNode readTree(String value) {
        try {
            return json.readTree(value);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private Empresa empresa(String name, long seq) {
        String cnpj = String.format("%014d", seq % 100_000_000_000_000L);
        return empresas.saveAndFlush(Empresa.builder().razaoSocial(name).nomeFantasia(name).cnpj(cnpj)
                .email(seq + "@empresa.test").ativo(true).build());
    }

    private Condominio condominio(Empresa empresa) {
        Condominio condominio = new Condominio();
        condominio.setEmpresa(empresa);
        condominio.setNome("Condomínio " + empresa.getNomeFantasia());
        condominio.setAtivo(true);
        return condominios.saveAndFlush(condominio);
    }

    private User user(Empresa empresa, RoleUser role, long seq) {
        return users.saveAndFlush(User.builder().empresa(empresa).condominio(empresa == empresaA ? condominioA : null)
                .nome(role.name()).email(seq + "@user.test").senha(passwords.encode(SENHA)).cpf(cpfValido(seq))
                .ativo(true).emailVerificado(false).role(role).build());
    }

    private String bearer(User user) {
        return "Bearer " + tokens.generateToken(user);
    }

    /** CPF com dígitos verificadores corretos (a API valida o DV). */
    static String cpfValido(long seed) {
        String base = String.format("%09d", Math.floorMod(seed * 7919L, 1_000_000_000L));
        if (base.chars().distinct().count() == 1) base = "12345678" + (seed % 9);
        int[] d = base.chars().map(c -> c - '0').toArray();
        int s1 = 0;
        for (int i = 0; i < 9; i++) s1 += d[i] * (10 - i);
        int dv1 = (s1 * 10) % 11 % 10;
        int s2 = 0;
        for (int i = 0; i < 9; i++) s2 += d[i] * (11 - i);
        s2 += dv1 * 2;
        int dv2 = (s2 * 10) % 11 % 10;
        return base + dv1 + dv2;
    }
}
