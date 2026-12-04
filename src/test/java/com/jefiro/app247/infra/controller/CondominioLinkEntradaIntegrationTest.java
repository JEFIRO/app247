package com.jefiro.app247.infra.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jefiro.app247.domain.model.Condominio;
import com.jefiro.app247.domain.model.Empresa;
import com.jefiro.app247.domain.model.auth.RoleUser;
import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.infra.repository.CondominioRepository;
import com.jefiro.app247.infra.repository.EmpresaRepository;
import com.jefiro.app247.infra.repository.UserRepository;
import com.jefiro.app247.infra.service.TokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.jpa.open-in-view=false",
        "spring.task.scheduling.enabled=false",
        "payment.reconciliation.startup.enabled=false",
        "app247.app-cliente.link-entrada-url=https://app.test/entrar/"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CondominioLinkEntradaIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired TokenService tokens;
    @Autowired EmpresaRepository empresas;
    @Autowired CondominioRepository condominios;
    @Autowired UserRepository users;

    @MockitoBean RedisTemplate<String, Object> redisTemplate;
    @MockitoBean StringRedisTemplate stringRedisTemplate;

    private Empresa empresaA;
    private Condominio condominioA;
    private Condominio condominioB;
    private User gestorA;

    @BeforeEach
    void setUp() {
        @SuppressWarnings("unchecked")
        ListOperations<String, Object> lists = org.mockito.Mockito.mock(ListOperations.class);
        org.mockito.Mockito.when(redisTemplate.opsForList()).thenReturn(lists);
        empresaA = empresa("A");
        Empresa empresaB = empresa("B");
        condominioA = condominio(empresaA, "A");
        condominioB = condominio(empresaB, "B");
        gestorA = user(empresaA, condominioA, RoleUser.ADMIN);
    }

    @Test
    void linkFixoVinculaContaAoCondominioSemVerificarCpfEEhIdempotente() throws Exception {
        JsonNode link = obterLink(gestorA, condominioA);
        String codigo = link.get("codigo").asText();
        assertThat(codigo).matches("[2-9A-HJKMNP-Z]{12}");
        assertThat(link.get("url").asText()).isEqualTo("https://app.test/entrar/" + codigo);
        assertThat(link.get("condominioNome").asText()).isEqualTo("Condomínio A");
        // Não expira nem muda sozinho: o mesmo código volta nas próximas consultas.
        assertThat(obterLink(gestorA, condominioA).get("codigo").asText()).isEqualTo(codigo);

        User cliente = user(null, null, RoleUser.USER);
        mvc.perform(get("/app-cliente/link-entrada/" + codigo.toLowerCase())
                        .header(HttpHeaders.AUTHORIZATION, bearer(cliente)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.empresaNome").value("Empresa A"))
                .andExpect(jsonPath("$.condominioNome").value("Condomínio A"))
                .andExpect(jsonPath("$.vinculoAtual").value("NENHUM"));

        String digitado = codigo.substring(0, 4) + "-" + codigo.substring(4).toLowerCase();
        String body = entrar(cliente, digitado)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("LINKED"))
                .andExpect(jsonPath("$.empresaId").value(empresaA.getId()))
                .andExpect(jsonPath("$.condominioId").value(condominioA.getIdCondominio()))
                .andExpect(jsonPath("$.cpfVerificationStatus").value("UNVERIFIED"))
                .andExpect(jsonPath("$.historicalPurchasesClaimed").value(false))
                .andReturn().getResponse().getContentAsString();

        User salvo = users.findById(cliente.getIdUser()).orElseThrow();
        assertThat(salvo.getCondominio().getIdCondominio()).isEqualTo(condominioA.getIdCondominio());
        assertThat(salvo.getEmpresa().getId()).isEqualTo(empresaA.getId());
        assertThat(salvo.getCpfVerifiedAt()).isNull();

        String novoToken = "Bearer " + objectMapper.readTree(body).get("accessToken").asText();
        mvc.perform(get("/app-cliente/compras").header(HttpHeaders.AUTHORIZATION, novoToken))
                .andExpect(status().isOk());

        // Escanear o QR de novo não muda nada.
        entrar(salvo, codigo).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("LINKED"));
        mvc.perform(get("/app-cliente/link-entrada/" + codigo).header(HttpHeaders.AUTHORIZATION, bearer(salvo)))
                .andExpect(jsonPath("$.vinculoAtual").value("ESTE_CONDOMINIO"));
    }

    @Test
    void regenerarDerrubaOCodigoAnterior() throws Exception {
        String antigo = obterLink(gestorA, condominioA).get("codigo").asText();
        String novo = objectMapper.readTree(mvc.perform(
                        post("/admin/app-cliente/condominios/" + condominioA.getIdCondominio() + "/link-entrada/regenerar")
                                .header(HttpHeaders.AUTHORIZATION, bearer(gestorA)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("codigo").asText();
        assertThat(novo).isNotEqualTo(antigo);

        entrar(user(null, null, RoleUser.USER), antigo)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONDOMINIO_LINK_INVALID"));
        entrar(user(null, null, RoleUser.USER), novo).andExpect(status().isOk());
    }

    @Test
    void contaDeOutroCondominioNaoTrocaEGestorNaoVeCondominioDeOutraEmpresa() throws Exception {
        String codigo = obterLink(gestorA, condominioA).get("codigo").asText();

        User deOutroCondominio = user(condominioB.getEmpresa(), condominioB, RoleUser.USER);
        entrar(deOutroCondominio, codigo)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TENANT_LINK_ALREADY_EXISTS"));
        assertThat(users.findById(deOutroCondominio.getIdUser()).orElseThrow()
                .getCondominio().getIdCondominio()).isEqualTo(condominioB.getIdCondominio());

        mvc.perform(get("/admin/app-cliente/condominios/" + condominioB.getIdCondominio() + "/link-entrada")
                        .header(HttpHeaders.AUTHORIZATION, bearer(gestorA)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONDOMINIUM_NOT_FOUND"));

        mvc.perform(get("/admin/app-cliente/condominios/" + condominioA.getIdCondominio() + "/link-entrada")
                        .header(HttpHeaders.AUTHORIZATION, bearer(user(null, null, RoleUser.USER))))
                .andExpect(status().isForbidden());
    }

    @Test
    void condominioDesativadoOuCodigoInexistenteNaoVincula() throws Exception {
        String codigo = obterLink(gestorA, condominioA).get("codigo").asText();
        condominioA.setAtivo(false);
        condominios.saveAndFlush(condominioA);

        entrar(user(null, null, RoleUser.USER), codigo)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONDOMINIO_LINK_INVALID"));
        entrar(user(null, null, RoleUser.USER), "ZZZZZZZZZZZZ")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONDOMINIO_LINK_INVALID"));
        mvc.perform(post("/app-cliente/link-entrada").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codigo\":\"" + codigo + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    private JsonNode obterLink(User gestor, Condominio condominio) throws Exception {
        return objectMapper.readTree(mvc.perform(
                        get("/admin/app-cliente/condominios/" + condominio.getIdCondominio() + "/link-entrada")
                                .header(HttpHeaders.AUTHORIZATION, bearer(gestor)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private org.springframework.test.web.servlet.ResultActions entrar(User user, String codigo) throws Exception {
        return mvc.perform(post("/app-cliente/link-entrada")
                .header(HttpHeaders.AUTHORIZATION, bearer(user))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"codigo\":\"" + codigo + "\"}"));
    }

    private Empresa empresa(String label) {
        String suffix = UUID.randomUUID().toString();
        return empresas.saveAndFlush(Empresa.builder().razaoSocial("Empresa " + label).nomeFantasia("Empresa " + label)
                .cnpj((suffix.replaceAll("\\D", "") + "12345678901234").substring(0, 14))
                .email(suffix + "@empresa.test").ativo(true).build());
    }

    private Condominio condominio(Empresa company, String label) {
        Condominio value = new Condominio();
        value.setEmpresa(company);
        value.setNome("Condomínio " + label);
        value.setAtivo(true);
        return condominios.saveAndFlush(value);
    }

    private User user(Empresa company, Condominio condo, RoleUser role) {
        return users.saveAndFlush(User.builder().empresa(company).condominio(condo).nome("Usuário")
                .email(UUID.randomUUID() + "@user.test").senha("{noop}senha").cpf(randomCpf())
                .ativo(true).emailVerificado(false).role(role).build());
    }

    private String bearer(User user) {
        return "Bearer " + tokens.generateToken(user);
    }

    private static String randomCpf() {
        int[] d = new int[11];
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int i = 0; i < 9; i++) d[i] = r.nextInt(10);
        for (int pos = 9; pos < 11; pos++) {
            int sum = 0;
            for (int i = 0; i < pos; i++) sum += d[i] * (pos + 1 - i);
            int rest = (sum * 10) % 11;
            d[pos] = rest == 10 ? 0 : rest;
        }
        StringBuilder sb = new StringBuilder();
        for (int v : d) sb.append(v);
        return sb.toString();
    }
}
