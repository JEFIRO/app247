package com.jefiro.app247.infra.controller;

import com.jefiro.app247.domain.model.Condominio;
import com.jefiro.app247.domain.model.Empresa;
import com.jefiro.app247.domain.model.auth.RoleUser;
import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.infra.repository.CondominioRepository;
import com.jefiro.app247.infra.repository.EmpresaRepository;
import com.jefiro.app247.infra.repository.SugestaoProdutoRepository;
import com.jefiro.app247.infra.repository.UserRepository;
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
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Sugestão de produto: morador envia só o nome; operador vê grupos sem identificar moradores. */
@SpringBootTest(properties = {
        "spring.jpa.open-in-view=false",
        "spring.task.scheduling.enabled=false",
        "payment.reconciliation.startup.enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SugestaoProdutoIntegrationTest {
    private static final AtomicLong CPF_SEQUENCE = new AtomicLong(20000000000L);

    @Autowired MockMvc mvc;
    @Autowired TokenService tokens;
    @Autowired EmpresaRepository empresas;
    @Autowired CondominioRepository condominios;
    @Autowired UserRepository users;
    @Autowired SugestaoProdutoRepository sugestoes;

    @MockitoBean StringRedisTemplate redis;
    @MockitoBean RedisTemplate<String, Object> redisTemplate;
    @MockitoBean ComprovanteService comprovantes;

    private Empresa empresa;
    private Condominio condominio;
    private String morador;
    private String moradorId;
    private String vizinho;
    private String admin;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ValueOperations<String, String> values = org.mockito.Mockito.mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        ListOperations<String, Object> lists = org.mockito.Mockito.mock(ListOperations.class);
        when(redisTemplate.opsForList()).thenReturn(lists);

        String suffix = UUID.randomUUID().toString().substring(0, 8);
        empresa = empresa(suffix);
        condominio = condominio(empresa, "Residencial " + suffix);
        User moradorUser = user(empresa, condominio, RoleUser.USER);
        moradorId = moradorUser.getIdUser();
        morador = bearer(moradorUser);
        vizinho = bearer(user(empresa, condominio, RoleUser.MORADOR));
        admin = bearer(user(empresa, null, RoleUser.ADMIN));
    }

    @Test
    void moradorRecebeSomenteConfirmacaoEPainelAgrupaPorNomeNormalizado() throws Exception {
        sugerir(morador, "Leite sem lactose")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.recebida").value(true))
                .andExpect(jsonPath("$.status").doesNotExist());
        // Mesmo morador, variação de caixa/acento/espaço: não conta de novo.
        sugerir(morador, "  LEITE sem   lactóse ").andExpect(status().isCreated());
        sugerir(vizinho, "leite sem lactose").andExpect(status().isCreated());
        sugerir(vizinho, "Pão de queijo").andExpect(status().isCreated());

        mvc.perform(get("/admin/sugestoes-produto").header(HttpHeaders.AUTHORIZATION, admin)
                        .param("condominioId", condominio.getIdCondominio()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].nomeNormalizado").value("leite sem lactose"))
                .andExpect(jsonPath("$[0].moradores").value(2))
                .andExpect(jsonPath("$[0].status").value("PENDENTE"))
                .andExpect(jsonPath("$[0].condominioNome").value(condominio.getNome()))
                .andExpect(jsonPath("$[0].userId").doesNotExist())
                .andExpect(jsonPath("$[1].nomeNormalizado").value("pao de queijo"))
                .andExpect(jsonPath("$[1].moradores").value(1));
    }

    @Test
    void operadorMarcaGrupoESugestaoNovaHerdaADecisao() throws Exception {
        sugerir(morador, "Sorvete de açaí").andExpect(status().isCreated());

        mvc.perform(put("/admin/sugestoes-produto/status").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusJson(condominio.getIdCondominio(), "sorvete de acai", "DESCARTADA")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.atualizadas").value(1))
                .andExpect(jsonPath("$.status").value("DESCARTADA"));

        sugerir(vizinho, "Sorvete de Açaí").andExpect(status().isCreated());

        mvc.perform(get("/admin/sugestoes-produto").header(HttpHeaders.AUTHORIZATION, admin)
                        .param("status", "DESCARTADA"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].moradores").value(2));
        mvc.perform(get("/admin/sugestoes-produto").header(HttpHeaders.AUTHORIZATION, admin)
                        .param("status", "PENDENTE"))
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void nomeVazioOuCurtoERecusado() throws Exception {
        sugerir(morador, "   ").andExpect(status().isBadRequest());
        sugerir(morador, "a").andExpect(status().isBadRequest());
        assertThat(sugestoes.existsByUserIdUserAndCondominioIdCondominioAndNomeNormalizado(
                moradorId, condominio.getIdCondominio(), "a")).isFalse();
        mvc.perform(get("/admin/sugestoes-produto").header(HttpHeaders.AUTHORIZATION, admin)
                        .param("condominioId", condominio.getIdCondominio()))
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void limiteDiarioPorMorador() throws Exception {
        for (int i = 0; i < 20; i++) sugerir(morador, "Produto " + i).andExpect(status().isCreated());
        sugerir(morador, "Produto extra")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("SUGGESTION_LIMIT_REACHED"));
    }

    @Test
    void moradorNaoAcessaPainelEOutraEmpresaNaoVeNemAltera() throws Exception {
        sugerir(morador, "Café em cápsula").andExpect(status().isCreated());

        mvc.perform(get("/admin/sugestoes-produto").header(HttpHeaders.AUTHORIZATION, morador))
                .andExpect(status().isForbidden());

        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Empresa outra = empresa(suffix);
        String adminOutra = bearer(user(outra, null, RoleUser.ADMIN));
        mvc.perform(get("/admin/sugestoes-produto").header(HttpHeaders.AUTHORIZATION, adminOutra))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/admin/sugestoes-produto").header(HttpHeaders.AUTHORIZATION, adminOutra)
                        .param("condominioId", condominio.getIdCondominio()))
                .andExpect(status().isNotFound());
        mvc.perform(put("/admin/sugestoes-produto/status").header(HttpHeaders.AUTHORIZATION, adminOutra)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusJson(condominio.getIdCondominio(), "cafe em capsula", "VOU_COLOCAR")))
                .andExpect(status().isNotFound());
    }

    @Test
    void sugestaoExigeAutenticacao() throws Exception {
        mvc.perform(post("/app-cliente/sugestoes-produto").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nome\":\"Leite\"}"))
                .andExpect(status().isUnauthorized());
    }

    private ResultActions sugerir(String authorization, String nome) throws Exception {
        String body = "{\"nome\":\"" + nome.replace("\"", "\\\"") + "\"}";
        return mvc.perform(post("/app-cliente/sugestoes-produto").header(HttpHeaders.AUTHORIZATION, authorization)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String statusJson(String condominioId, String nomeNormalizado, String status) {
        return "{\"condominioId\":\"" + condominioId + "\",\"nomeNormalizado\":\"" + nomeNormalizado
                + "\",\"status\":\"" + status + "\"}";
    }

    private String bearer(User user) {
        return "Bearer " + tokens.generateToken(user);
    }

    private Empresa empresa(String suffix) {
        String cnpj = ("30" + suffix.replaceAll("\\D", "") + "123456789012").substring(0, 14);
        return empresas.saveAndFlush(Empresa.builder().razaoSocial("Empresa " + suffix).nomeFantasia("Empresa " + suffix)
                .cnpj(cnpj).email(suffix + "@empresa.test").ativo(true).build());
    }

    private Condominio condominio(Empresa owner, String nome) {
        Condominio value = new Condominio(); value.setEmpresa(owner); value.setNome(nome); value.setAtivo(true);
        return condominios.saveAndFlush(value);
    }

    private User user(Empresa owner, Condominio condo, RoleUser role) {
        String cpf = Long.toString(CPF_SEQUENCE.getAndIncrement());
        return users.saveAndFlush(User.builder().empresa(owner).condominio(condo).nome("Pessoa")
                .email(cpf + "@teste.test").senha("{noop}senha").cpf(cpf).ativo(true).emailVerificado(false)
                .role(role).build());
    }
}
