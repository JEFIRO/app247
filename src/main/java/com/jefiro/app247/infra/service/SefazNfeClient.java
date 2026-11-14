package com.jefiro.app247.infra.service;

import com.jefiro.app247.infra.exception.ApiBusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.crypto.dsig.*;
import javax.xml.crypto.dsig.dom.DOMSignContext;
import javax.xml.crypto.dsig.keyinfo.KeyInfoFactory;
import javax.xml.crypto.dsig.spec.C14NMethodParameterSpec;
import javax.xml.crypto.dsig.spec.TransformParameterSpec;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayInputStream;
import java.io.StringWriter;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.zip.GZIPInputStream;

/**
 * Cliente dos web services nacionais da NF-e (Ambiente Nacional, autenticado com o A1 da Empresa):
 * <ul>
 *   <li>NFeDistribuicaoDFe, consulta por chave ({@code consChNFe});</li>
 *   <li>NFeRecepcaoEvento4, manifestação "Ciência da Operação" (210210), que libera o XML completo.</li>
 * </ul>
 * Sem a ciência, a SEFAZ entrega só o resumo ({@code resNFe}), sem os itens.
 */
@Component
public class SefazNfeClient {
    static final String NS_NFE = "http://www.portalfiscal.inf.br/nfe";
    static final String ACTION_DISTRIBUICAO =
            "http://www.portalfiscal.inf.br/nfe/wsdl/NFeDistribuicaoDFe/nfeDistDFeInteresse";
    static final String ACTION_EVENTO =
            "http://www.portalfiscal.inf.br/nfe/wsdl/NFeRecepcaoEvento4/nfeRecepcaoEvento";
    private static final Set<String> EVENTO_OK = Set.of("135", "136", "573"); // 573: ciência já registrada
    private static final Map<String, String> UF_IBGE = Map.ofEntries(
            Map.entry("RO", "11"), Map.entry("AC", "12"), Map.entry("AM", "13"), Map.entry("RR", "14"),
            Map.entry("PA", "15"), Map.entry("AP", "16"), Map.entry("TO", "17"), Map.entry("MA", "21"),
            Map.entry("PI", "22"), Map.entry("CE", "23"), Map.entry("RN", "24"), Map.entry("PB", "25"),
            Map.entry("PE", "26"), Map.entry("AL", "27"), Map.entry("SE", "28"), Map.entry("BA", "29"),
            Map.entry("MG", "31"), Map.entry("ES", "32"), Map.entry("RJ", "33"), Map.entry("SP", "35"),
            Map.entry("PR", "41"), Map.entry("SC", "42"), Map.entry("RS", "43"), Map.entry("MS", "50"),
            Map.entry("MT", "51"), Map.entry("GO", "52"), Map.entry("DF", "53"));

    public record Documento(String schema, byte[] xml) {
        boolean procNFe() { return schema != null && schema.startsWith("procNFe"); }
        boolean resumo() { return schema != null && schema.startsWith("resNFe"); }
    }

    public record RespostaDistribuicao(String cStat, String motivo, List<Documento> documentos) {}

    private final SefazTransporte transporte;
    private final String ambiente;
    private final URI urlDistribuicao;
    private final URI urlEvento;

    public SefazNfeClient(SefazTransporte transporte,
                          @Value("${nfe.sefaz.ambiente:1}") String ambiente,
                          @Value("${nfe.sefaz.distribuicao-url:}") String urlDistribuicao,
                          @Value("${nfe.sefaz.evento-url:}") String urlEvento) {
        if (!ambiente.equals("1") && !ambiente.equals("2")) {
            throw new IllegalStateException("nfe.sefaz.ambiente deve ser 1 (produção) ou 2 (homologação)");
        }
        boolean producao = ambiente.equals("1");
        this.transporte = transporte;
        this.ambiente = ambiente;
        this.urlDistribuicao = URI.create(urlDistribuicao.isBlank() ? (producao
                ? "https://www1.nfe.fazenda.gov.br/NFeDistribuicaoDFe/NFeDistribuicaoDFe.asmx"
                : "https://hom1.nfe.fazenda.gov.br/NFeDistribuicaoDFe/NFeDistribuicaoDFe.asmx") : urlDistribuicao);
        this.urlEvento = URI.create(urlEvento.isBlank() ? (producao
                ? "https://www.nfe.fazenda.gov.br/NFeRecepcaoEvento4/NFeRecepcaoEvento4.asmx"
                : "https://hom1.nfe.fazenda.gov.br/NFeRecepcaoEvento4/NFeRecepcaoEvento4.asmx") : urlEvento);
    }

    /**
     * Baixa o XML completo (procNFe) da nota. Se a SEFAZ só tiver o resumo, registra a Ciência da
     * Operação e consulta de novo. Vazio quando a SEFAZ não encontra a nota para este CNPJ.
     */
    public Optional<byte[]> baixarProcNFe(CertificadoA1 certificado, String cnpjInteressado, String ufEmpresa,
                                          String chave) {
        String cUFAutor = UF_IBGE.getOrDefault(ufEmpresa == null ? "" : ufEmpresa.trim().toUpperCase(Locale.ROOT),
                chave.substring(0, 2));
        RespostaDistribuicao resposta = consultar(certificado, cnpjInteressado, cUFAutor, chave);
        Optional<Documento> proc = procNFe(resposta);
        if (proc.isPresent()) return proc.map(Documento::xml);
        if (resposta.documentos().stream().noneMatch(Documento::resumo)) return Optional.empty();

        registrarCiencia(certificado, cnpjInteressado, chave);
        proc = procNFe(consultar(certificado, cnpjInteressado, cUFAutor, chave));
        if (proc.isPresent()) return proc.map(Documento::xml);
        throw new ApiBusinessException(HttpStatus.CONFLICT, "NFE_XML_PENDENTE",
                "Ciência da Operação registrada na SEFAZ. O XML completo costuma ficar disponível em alguns minutos: "
                        + "tente buscar de novo.");
    }

    RespostaDistribuicao consultar(CertificadoA1 certificado, String cnpj, String cUFAutor, String chave) {
        String dados = "<distDFeInt xmlns=\"" + NS_NFE + "\" versao=\"1.01\">"
                + "<tpAmb>" + ambiente + "</tpAmb><cUFAutor>" + cUFAutor + "</cUFAutor><CNPJ>" + cnpj + "</CNPJ>"
                + "<consChNFe><chNFe>" + chave + "</chNFe></consChNFe></distDFeInt>";
        String envelope = envelope("<nfeDistDFeInteresse xmlns=\"http://www.portalfiscal.inf.br/nfe/wsdl/NFeDistribuicaoDFe\">"
                + "<nfeDadosMsg>" + dados + "</nfeDadosMsg></nfeDistDFeInteresse>");
        Element ret = retorno(transporte.enviar(urlDistribuicao, ACTION_DISTRIBUICAO, envelope, certificado),
                "retDistDFeInt");
        String cStat = texto(ret, "cStat");
        String motivo = texto(ret, "xMotivo");
        switch (cStat) {
            case "138" -> { }
            case "137" -> { return new RespostaDistribuicao(cStat, motivo, List.of()); }
            case "656" -> throw new ApiBusinessException(HttpStatus.TOO_MANY_REQUESTS, "SEFAZ_CONSUMO_INDEVIDO",
                    "A SEFAZ bloqueou novas consultas por consumo indevido. Aguarde 1 hora e tente de novo.");
            case "632" -> throw new IllegalStateException("A SEFAZ não disponibiliza mais esta NF-e para download (prazo encerrado). Peça o XML ao fornecedor.");
            case "653" -> throw new IllegalStateException("Esta NF-e foi cancelada pelo emitente.");
            case "654" -> throw new IllegalStateException("Esta NF-e foi denegada pela SEFAZ.");
            default -> throw new IllegalStateException("SEFAZ: " + motivo + " (cStat " + cStat + ")");
        }
        List<Documento> documentos = new ArrayList<>();
        NodeList docs = ret.getElementsByTagNameNS(NS_NFE, "docZip");
        for (int i = 0; i < docs.getLength(); i++) {
            Element doc = (Element) docs.item(i);
            documentos.add(new Documento(doc.getAttribute("schema"), gunzip(doc.getTextContent().trim())));
        }
        return new RespostaDistribuicao(cStat, motivo, documentos);
    }

    void registrarCiencia(CertificadoA1 certificado, String cnpj, String chave) {
        String envEvento = eventoCienciaAssinado(certificado, cnpj, chave, ZonedDateTime.now(ZoneId.of("America/Sao_Paulo")));
        String envelope = envelope("<nfeDadosMsg xmlns=\"http://www.portalfiscal.inf.br/nfe/wsdl/NFeRecepcaoEvento4\">"
                + envEvento + "</nfeDadosMsg>");
        Element ret = retorno(transporte.enviar(urlEvento, ACTION_EVENTO, envelope, certificado), "retEnvEvento");
        String cStatLote = texto(ret, "cStat");
        if (!"128".equals(cStatLote)) {
            throw new IllegalStateException("SEFAZ recusou a Ciência da Operação: " + texto(ret, "xMotivo")
                    + " (cStat " + cStatLote + ")");
        }
        Element infEvento = (Element) ret.getElementsByTagNameNS(NS_NFE, "infEvento").item(0);
        String cStat = infEvento == null ? null : texto(infEvento, "cStat");
        if (!EVENTO_OK.contains(cStat)) {
            throw new IllegalStateException("SEFAZ recusou a Ciência da Operação: "
                    + (infEvento == null ? "sem retorno do evento" : texto(infEvento, "xMotivo")) + " (cStat " + cStat + ")");
        }
    }

    /** envEvento com o infEvento assinado (XMLDSig envelopada, RSA-SHA1, C14N), como pede o Manual da NF-e. */
    String eventoCienciaAssinado(CertificadoA1 certificado, String cnpj, String chave, ZonedDateTime quando) {
        String id = "ID210210" + chave + "01";
        String dhEvento = quando.truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        String xml = "<envEvento xmlns=\"" + NS_NFE + "\" versao=\"1.00\"><idLote>" + System.currentTimeMillis()
                + "</idLote><evento versao=\"1.00\"><infEvento Id=\"" + id + "\"><cOrgao>91</cOrgao>"
                + "<tpAmb>" + ambiente + "</tpAmb><CNPJ>" + cnpj + "</CNPJ><chNFe>" + chave + "</chNFe>"
                + "<dhEvento>" + dhEvento + "</dhEvento><tpEvento>210210</tpEvento><nSeqEvento>1</nSeqEvento>"
                + "<verEvento>1.00</verEvento><detEvento versao=\"1.00\"><descEvento>Ciencia da Operacao</descEvento>"
                + "</detEvento></infEvento></evento></envEvento>";
        try {
            Document doc = XmlSeguro.ler(xml.getBytes(StandardCharsets.UTF_8));
            Element infEvento = (Element) doc.getElementsByTagNameNS(NS_NFE, "infEvento").item(0);
            infEvento.setIdAttribute("Id", true);
            XMLSignatureFactory fac = XMLSignatureFactory.getInstance("DOM");
            Reference ref = fac.newReference("#" + id, fac.newDigestMethod(DigestMethod.SHA1, null),
                    List.of(fac.newTransform(Transform.ENVELOPED, (TransformParameterSpec) null),
                            fac.newTransform(CanonicalizationMethod.INCLUSIVE, (TransformParameterSpec) null)),
                    null, null);
            SignedInfo signedInfo = fac.newSignedInfo(
                    fac.newCanonicalizationMethod(CanonicalizationMethod.INCLUSIVE, (C14NMethodParameterSpec) null),
                    fac.newSignatureMethod("http://www.w3.org/2000/09/xmldsig#rsa-sha1", null), List.of(ref));
            KeyInfoFactory kif = fac.getKeyInfoFactory();
            var keyInfo = kif.newKeyInfo(List.of(kif.newX509Data(List.of(certificado.certificado()))));
            fac.newXMLSignature(signedInfo, keyInfo)
                    .sign(new DOMSignContext(certificado.chavePrivada(), infEvento.getParentNode()));
            var transformer = TransformerFactory.newInstance().newTransformer();
            transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
            StringWriter out = new StringWriter();
            transformer.transform(new DOMSource(doc), new StreamResult(out));
            return out.toString();
        } catch (Exception ex) {
            throw new IllegalStateException("Não foi possível assinar a Ciência da Operação com o certificado", ex);
        }
    }

    private static String envelope(String corpo) {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<soap12:Envelope xmlns:soap12=\"http://www.w3.org/2003/05/soap-envelope\"><soap12:Body>"
                + corpo + "</soap12:Body></soap12:Envelope>";
    }

    private static Element retorno(String soap, String nome) {
        try {
            Document doc = XmlSeguro.ler(soap.getBytes(StandardCharsets.UTF_8));
            NodeList ret = doc.getElementsByTagNameNS(NS_NFE, nome);
            if (ret.getLength() > 0) return (Element) ret.item(0);
            NodeList fault = doc.getElementsByTagNameNS("*", "Text");
            String motivo = fault.getLength() > 0 ? fault.item(0).getTextContent() : "resposta sem " + nome;
            throw new ApiBusinessException(HttpStatus.BAD_GATEWAY, "SEFAZ_RESPOSTA_INVALIDA", "SEFAZ: " + motivo);
        } catch (ApiBusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ApiBusinessException(HttpStatus.BAD_GATEWAY, "SEFAZ_RESPOSTA_INVALIDA",
                    "A SEFAZ devolveu uma resposta que não é XML");
        }
    }

    private static Optional<Documento> procNFe(RespostaDistribuicao resposta) {
        return resposta.documentos().stream().filter(Documento::procNFe).findFirst();
    }

    private static String texto(Element pai, String nome) {
        NodeList nodes = pai.getElementsByTagNameNS(NS_NFE, nome);
        return nodes.getLength() == 0 ? null : nodes.item(0).getTextContent().trim();
    }

    private static byte[] gunzip(String base64) {
        try (var in = new GZIPInputStream(new ByteArrayInputStream(Base64.getMimeDecoder().decode(base64)))) {
            return in.readNBytes(5 * 1024 * 1024);
        } catch (Exception ex) {
            throw new ApiBusinessException(HttpStatus.BAD_GATEWAY, "SEFAZ_RESPOSTA_INVALIDA",
                    "Documento da SEFAZ ilegível (docZip)");
        }
    }
}
