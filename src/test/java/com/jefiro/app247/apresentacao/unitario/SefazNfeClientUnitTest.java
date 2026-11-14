package com.jefiro.app247.apresentacao.unitario;

import com.jefiro.app247.infra.exception.ApiBusinessException;
import com.jefiro.app247.infra.service.CertificadoA1;
import com.jefiro.app247.infra.service.SefazNfeClient;
import com.jefiro.app247.infra.service.SefazTransporte;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.crypto.dsig.XMLSignature;
import javax.xml.crypto.dsig.XMLSignatureFactory;
import javax.xml.crypto.dsig.dom.DOMValidateContext;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Deque;
import java.util.List;
import java.util.zip.GZIPOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Fluxo da distribuição de DF-e com um transporte falso no lugar da SEFAZ. */
class SefazNfeClientUnitTest {
    private static final String CHAVE = "29261111222333000181550010000012341123456783";
    private static final String NS = "http://www.portalfiscal.inf.br/nfe";

    record Chamada(URI url, String action, String envelope) {}

    private final List<Chamada> chamadas = new ArrayList<>();
    private final Deque<String> respostas = new ArrayDeque<>();
    private final SefazTransporte transporte = (url, action, envelope, cert) -> {
        chamadas.add(new Chamada(url, action, envelope));
        return respostas.removeFirst();
    };
    private CertificadoA1 certificado;
    private SefazNfeClient client;

    @BeforeEach
    void setUp() throws Exception {
        byte[] pfx = getClass().getResourceAsStream("/nfe/a1-teste.pfx").readAllBytes();
        certificado = CertificadoA1.abrir(pfx, "teste123");
        client = new SefazNfeClient(transporte, "2", "", "");
    }

    @Test
    @DisplayName("Certificado de teste: CNPJ vem do CN quando não há OID ICP-Brasil")
    void cnpjDoCertificado() {
        assertThat(certificado.cnpj()).isEqualTo("24700000000162");
    }

    @Test
    @DisplayName("Com o XML completo disponível, baixa direto, sem manifestar")
    void baixaDireto() throws Exception {
        respostas.add(distribuicao("138", doc("procNFe_v4.00.xsd", nfe())));
        byte[] xml = client.baixarProcNFe(certificado, "24700000000162", "BA", CHAVE).orElseThrow();
        assertThat(xml).isEqualTo(nfe());
        assertThat(chamadas).hasSize(1);
        String env = chamadas.get(0).envelope();
        assertThat(chamadas.get(0).url().getHost()).isEqualTo("hom1.nfe.fazenda.gov.br");
        assertThat(env).contains("<tpAmb>2</tpAmb>", "<cUFAutor>29</cUFAutor>", "<CNPJ>24700000000162</CNPJ>",
                "<chNFe>" + CHAVE + "</chNFe>", "versao=\"1.01\"");
    }

    @Test
    @DisplayName("Só com o resumo: registra a Ciência assinada e baixa na segunda consulta")
    void manifestaCiencia() throws Exception {
        respostas.add(distribuicao("138", doc("resNFe_v1.01.xsd", ("<resNFe xmlns=\"" + NS + "\"/>").getBytes())));
        respostas.add(retEvento("128", "135"));
        respostas.add(distribuicao("138", doc("procNFe_v4.00.xsd", nfe())));

        assertThat(client.baixarProcNFe(certificado, "24700000000162", "SP", CHAVE)).isPresent();
        assertThat(chamadas).hasSize(3);
        assertThat(chamadas.get(0).envelope()).contains("<cUFAutor>35</cUFAutor>");
        Chamada evento = chamadas.get(1);
        assertThat(evento.action()).endsWith("nfeRecepcaoEvento");
        assertThat(evento.envelope()).contains("<tpEvento>210210</tpEvento>", "<cOrgao>91</cOrgao>",
                "Id=\"ID210210" + CHAVE + "01\"");
        assertThat(assinaturaValida(evento.envelope())).isTrue();
    }

    @Test
    @DisplayName("Ciência registrada mas XML ainda não liberado pede para tentar de novo")
    void xmlPendente() throws Exception {
        String resumo = distribuicao("138", doc("resNFe_v1.01.xsd", ("<resNFe xmlns=\"" + NS + "\"/>").getBytes()));
        respostas.add(resumo);
        respostas.add(retEvento("128", "573"));
        respostas.add(resumo);
        assertThatThrownBy(() -> client.baixarProcNFe(certificado, "24700000000162", "BA", CHAVE))
                .isInstanceOf(ApiBusinessException.class).hasMessageContaining("tente buscar de novo");
    }

    @Test
    @DisplayName("Nota não encontrada volta vazio; consumo indevido e evento recusado viram erro claro")
    void erros() {
        respostas.add(distribuicao("137"));
        assertThat(client.baixarProcNFe(certificado, "24700000000162", "BA", CHAVE)).isEmpty();

        respostas.add(distribuicao("656"));
        assertThatThrownBy(() -> client.baixarProcNFe(certificado, "24700000000162", "BA", CHAVE))
                .hasMessageContaining("consumo indevido");

        respostas.add(distribuicao("138", doc("resNFe_v1.01.xsd", ("<resNFe xmlns=\"" + NS + "\"/>").getBytes())));
        respostas.add(retEvento("128", "494"));
        assertThatThrownBy(() -> client.baixarProcNFe(certificado, "24700000000162", "BA", CHAVE))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("cStat 494");
    }

    private boolean assinaturaValida(String soap) throws Exception {
        var f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        // A SEFAZ valida o envEvento tirado de dentro do nfeDadosMsg, fora do envelope SOAP.
        String envEvento = soap.substring(soap.indexOf("<envEvento"), soap.indexOf("</envEvento>") + 12);
        Document doc = f.newDocumentBuilder().parse(new ByteArrayInputStream(envEvento.getBytes(StandardCharsets.UTF_8)));
        Element inf = (Element) doc.getElementsByTagNameNS(NS, "infEvento").item(0);
        inf.setIdAttribute("Id", true);
        var sig = doc.getElementsByTagNameNS(XMLSignature.XMLNS, "Signature").item(0);
        DOMValidateContext ctx = new DOMValidateContext(certificado.certificado().getPublicKey(), sig);
        ctx.setProperty("org.jcp.xml.dsig.secureValidation", Boolean.FALSE); // SHA-1, exigido pela SEFAZ
        return XMLSignatureFactory.getInstance("DOM").unmarshalXMLSignature(ctx).validate(ctx);
    }

    private byte[] nfe() throws Exception {
        return getClass().getResourceAsStream("/nfe/nfe-exemplo.xml").readAllBytes();
    }

    private static String doc(String schema, byte[] xml) {
        try {
            var out = new ByteArrayOutputStream();
            try (var gz = new GZIPOutputStream(out)) { gz.write(xml); }
            return "<docZip NSU=\"000000000000001\" schema=\"" + schema + "\">"
                    + Base64.getEncoder().encodeToString(out.toByteArray()) + "</docZip>";
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static String distribuicao(String cStat, String... docs) {
        return soap("<retDistDFeInt xmlns=\"" + NS + "\" versao=\"1.01\"><tpAmb>2</tpAmb><cStat>" + cStat
                + "</cStat><xMotivo>motivo " + cStat + "</xMotivo>"
                + (docs.length == 0 ? "" : "<loteDistDFeInt>" + String.join("", docs) + "</loteDistDFeInt>")
                + "</retDistDFeInt>");
    }

    private static String retEvento(String cStatLote, String cStatEvento) {
        return soap("<retEnvEvento xmlns=\"" + NS + "\" versao=\"1.00\"><cStat>" + cStatLote + "</cStat>"
                + "<xMotivo>Lote processado</xMotivo><retEvento versao=\"1.00\"><infEvento><cStat>" + cStatEvento
                + "</cStat><xMotivo>evento " + cStatEvento + "</xMotivo></infEvento></retEvento></retEnvEvento>");
    }

    private static String soap(String corpo) {
        return "<soap:Envelope xmlns:soap=\"http://www.w3.org/2003/05/soap-envelope\"><soap:Body>"
                + corpo + "</soap:Body></soap:Envelope>";
    }
}
