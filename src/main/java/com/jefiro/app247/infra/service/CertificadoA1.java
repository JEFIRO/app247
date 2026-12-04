package com.jefiro.app247.infra.service;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.CertificateParsingException;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Certificado A1 (PKCS#12) aberto em memória: chave privada, certificado e o CNPJ do titular. */
public record CertificadoA1(KeyStore keyStore, char[] senha, PrivateKey chavePrivada,
                            X509Certificate certificado, String cnpj, String titular) {

    /** OID ICP-Brasil do CNPJ da pessoa jurídica no SubjectAltName (otherName). */
    private static final byte[] OID_CNPJ = {0x06, 0x05, 0x60, 0x4C, 0x01, 0x03, 0x03};
    private static final Pattern CN = Pattern.compile("CN=([^,]+)");
    private static final Pattern CNPJ_NO_CN = Pattern.compile(":([0-9A-Z]{12}\\d{2})\\s*$");

    public static CertificadoA1 abrir(byte[] pfx, String senha) {
        char[] chars = senha == null ? new char[0] : senha.toCharArray();
        KeyStore keyStore;
        try {
            keyStore = KeyStore.getInstance("PKCS12");
            keyStore.load(new ByteArrayInputStream(pfx), chars);
        } catch (java.io.IOException ex) {
            throw new IllegalArgumentException("Senha do certificado incorreta ou arquivo .pfx inválido");
        } catch (Exception ex) {
            throw new IllegalArgumentException("Arquivo .pfx inválido");
        }
        try {
            for (String alias : Collections.list(keyStore.aliases())) {
                if (!keyStore.isKeyEntry(alias)) continue;
                PrivateKey chave = (PrivateKey) keyStore.getKey(alias, chars);
                X509Certificate cert = (X509Certificate) keyStore.getCertificate(alias);
                if (chave == null || cert == null) continue;
                String titular = titular(cert);
                return new CertificadoA1(keyStore, chars, chave, cert, cnpj(cert, titular), titular);
            }
        } catch (Exception ex) {
            throw new IllegalArgumentException("Não foi possível ler a chave privada do certificado");
        }
        throw new IllegalArgumentException("O arquivo .pfx não tem chave privada (não é um certificado A1)");
    }

    public Instant validoDe() { return certificado.getNotBefore().toInstant(); }

    public Instant validoAte() { return certificado.getNotAfter().toInstant(); }

    public boolean vencido() { return Instant.now().isAfter(validoAte()); }

    private static String titular(X509Certificate cert) {
        Matcher m = CN.matcher(cert.getSubjectX500Principal().getName());
        return m.find() ? m.group(1).trim() : cert.getSubjectX500Principal().getName();
    }

    /** CNPJ pelo otherName ICP-Brasil; se não houver, pelo padrão "RAZÃO SOCIAL:CNPJ" do CN. */
    private static String cnpj(X509Certificate cert, String titular) throws CertificateParsingException {
        var nomes = cert.getSubjectAlternativeNames();
        if (nomes != null) {
            for (List<?> nome : nomes) {
                if (!Integer.valueOf(0).equals(nome.get(0)) || !(nome.get(1) instanceof byte[] der)) continue;
                int i = indexOf(der, OID_CNPJ);
                if (i < 0) continue;
                String resto = new String(der, i + OID_CNPJ.length, der.length - i - OID_CNPJ.length,
                        StandardCharsets.ISO_8859_1);
                Matcher digitos = Pattern.compile("[0-9A-Z]{12}\\d{2}").matcher(resto);
                if (digitos.find()) return digitos.group();
            }
        }
        Matcher m = CNPJ_NO_CN.matcher(titular);
        if (m.find()) return m.group(1);
        throw new IllegalArgumentException("O certificado não é um e-CNPJ: CNPJ do titular não encontrado");
    }

    private static int indexOf(byte[] dados, byte[] alvo) {
        for (int i = 0; i <= dados.length - alvo.length; i++) {
            int j = 0;
            while (j < alvo.length && dados[i + j] == alvo[j]) j++;
            if (j == alvo.length) return i;
        }
        return -1;
    }
}
