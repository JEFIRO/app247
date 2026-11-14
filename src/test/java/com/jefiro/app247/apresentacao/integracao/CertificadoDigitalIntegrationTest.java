package com.jefiro.app247.apresentacao.integracao;

import com.jefiro.app247.domain.model.Empresa;
import com.jefiro.app247.domain.model.auth.RoleUser;
import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.infra.service.SefazTransporte;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Certificado A1 da Empresa ({@code /empresas/me/certificado-digital}) e a busca da NF-e na SEFAZ com ele. */
class CertificadoDigitalIntegrationTest extends IntegracaoBase {
    private static final String CHAVE = "29261111222333000181550010000012341123456783";
    private static final String URL = "/empresas/me/certificado-digital";

    @MockitoBean SefazTransporte transporte;
    private User admin;

    @BeforeEach
    void cenario() {
        admin = novoUsuario(empresa("24.700.000/0001-62"), "39053344705", RoleUser.ADMIN);
    }

    @Test
    @DisplayName("Cadastra o A1, libera a busca na SEFAZ, importa a nota e remove o certificado")
    void cicloCompleto() throws Exception {
        mvc.perform(get(URL).header("Authorization", bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cadastrado").value(false))
                .andExpect(jsonPath("$.servidorConfigurado").value(true));

        enviar(admin, "teste123")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cadastrado").value(true))
                .andExpect(jsonPath("$.cnpj").value("24700000000162"))
                .andExpect(jsonPath("$.vencido").value(false));

        mvc.perform(get("/estoque-empresa/notas-fiscais/chave/" + CHAVE).header("Authorization", bearer(admin)))
                .andExpect(jsonPath("$.sefazDisponivel").value(true))
                .andExpect(jsonPath("$.mensagem").value("Pronta para buscar na SEFAZ"));

        when(transporte.enviar(any(), any(), any(), any())).thenReturn(procNFe());
        mvc.perform(post("/estoque-empresa/notas-fiscais/chave/" + CHAVE + "/importar")
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.chave").value(CHAVE))
                .andExpect(jsonPath("$.totalItens").value(4));

        mvc.perform(delete(URL).header("Authorization", bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cadastrado").value(false));
    }

    @Test
    @DisplayName("Recusa senha errada, certificado de outro CNPJ e quem não é administrador")
    void recusas() throws Exception {
        enviar(admin, "errada").andExpect(status().isBadRequest());

        User outro = novoUsuario(empresa("99.888.777/0001-66"), "52998224725", RoleUser.ADMIN);
        enviar(outro, "teste123").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("outro CNPJ")));

        User gerente = novoUsuario(admin.getEmpresa(), "11144477735", RoleUser.GERENTE);
        enviar(gerente, "teste123").andExpect(status().isForbidden());
    }

    private Empresa empresa(String cnpj) {
        String sufixo = UUID.randomUUID().toString().substring(0, 8);
        return empresas.saveAndFlush(Empresa.builder().razaoSocial("Mundo " + sufixo).nomeFantasia("Mundo " + sufixo)
                .cnpj(cnpj).estado("BA").email(sufixo + "@empresa.test").ativo(true).build());
    }

    private ResultActions enviar(User user, String senha) throws Exception {
        byte[] pfx = getClass().getResourceAsStream("/nfe/a1-teste.pfx").readAllBytes();
        return mvc.perform(multipart(URL)
                .file(new MockMultipartFile("file", "a1.pfx", "application/x-pkcs12", pfx))
                .param("senha", senha)
                .header("Authorization", bearer(user)));
    }

    private String procNFe() throws Exception {
        byte[] xml = getClass().getResourceAsStream("/nfe/nfe-exemplo.xml").readAllBytes();
        var out = new ByteArrayOutputStream();
        try (var gz = new GZIPOutputStream(out)) { gz.write(xml); }
        return "<soap:Envelope xmlns:soap=\"http://www.w3.org/2003/05/soap-envelope\"><soap:Body>"
                + "<retDistDFeInt xmlns=\"http://www.portalfiscal.inf.br/nfe\" versao=\"1.01\"><cStat>138</cStat>"
                + "<xMotivo>Documento localizado</xMotivo><loteDistDFeInt><docZip NSU=\"1\" schema=\"procNFe_v4.00.xsd\">"
                + Base64.getEncoder().encodeToString(out.toByteArray())
                + "</docZip></loteDistDFeInt></retDistDFeInt></soap:Body></soap:Envelope>";
    }
}
