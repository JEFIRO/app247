package com.jefiro.app247.infra.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Cifra o certificado A1 e a senha com AES-256-GCM. A chave vem de CERTIFICADO_DIGITAL_KEY
 * (32 bytes em Base64, ex.: {@code openssl rand -base64 32}); sem ela, a busca na SEFAZ fica desligada.
 */
@Component
public class CertificadoCifra {
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private final SecretKeySpec chave;
    private final SecureRandom random = new SecureRandom();

    public CertificadoCifra(@Value("${app247.certificado-digital.chave:}") String chaveBase64) {
        if (chaveBase64 == null || chaveBase64.isBlank()) {
            chave = null;
            return;
        }
        byte[] bytes = Base64.getDecoder().decode(chaveBase64.trim());
        if (bytes.length != 32) throw new IllegalStateException("CERTIFICADO_DIGITAL_KEY deve ter 32 bytes em Base64");
        chave = new SecretKeySpec(bytes, "AES");
    }

    public boolean configurada() { return chave != null; }

    public byte[] cifrar(byte[] dados) {
        exigirChave();
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, chave, new GCMParameterSpec(TAG_BITS, iv));
            byte[] cifrado = cipher.doFinal(dados);
            return ByteBuffer.allocate(iv.length + cifrado.length).put(iv).put(cifrado).array();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Falha ao cifrar o certificado", ex);
        }
    }

    public byte[] decifrar(byte[] dados) {
        exigirChave();
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, chave, new GCMParameterSpec(TAG_BITS, dados, 0, IV_BYTES));
            return cipher.doFinal(dados, IV_BYTES, dados.length - IV_BYTES);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Não foi possível abrir o certificado salvo. A chave CERTIFICADO_DIGITAL_KEY mudou?", ex);
        }
    }

    private void exigirChave() {
        if (chave == null) {
            throw new IllegalStateException("Certificado digital indisponível: configure CERTIFICADO_DIGITAL_KEY no servidor");
        }
    }
}
