package com.jefiro.app247.infra.service;

import com.jefiro.app247.infra.exception.ApiBusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

@Component
public class SefazHttpTransporte implements SefazTransporte {

    @Override
    public String enviar(URI url, String soapAction, String envelope, CertificadoA1 certificado) {
        try {
            KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            kmf.init(certificado.keyStore(), certificado.senha());
            SSLContext ssl = SSLContext.getInstance("TLS");
            ssl.init(kmf.getKeyManagers(), null, null);
            HttpClient client = HttpClient.newBuilder().sslContext(ssl)
                    .connectTimeout(Duration.ofSeconds(15)).build();
            HttpRequest request = HttpRequest.newBuilder(url)
                    .timeout(Duration.ofSeconds(40))
                    .header("Content-Type", "application/soap+xml; charset=utf-8; action=\"" + soapAction + "\"")
                    .POST(HttpRequest.BodyPublishers.ofString(envelope, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            // Erros SOAP também chegam como 500 com Fault no corpo; quem lê o XML decide.
            if (response.statusCode() >= 400 && !response.body().contains("Envelope")) {
                throw new ApiBusinessException(HttpStatus.BAD_GATEWAY, "SEFAZ_HTTP_" + response.statusCode(),
                        "A SEFAZ respondeu com erro HTTP " + response.statusCode());
            }
            return response.body();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ApiBusinessException(HttpStatus.BAD_GATEWAY, "SEFAZ_INDISPONIVEL", "Consulta à SEFAZ interrompida");
        } catch (IOException ex) {
            throw new ApiBusinessException(HttpStatus.BAD_GATEWAY, "SEFAZ_INDISPONIVEL",
                    "Não foi possível falar com a SEFAZ: " + ex.getMessage());
        } catch (java.security.GeneralSecurityException ex) {
            throw new IllegalStateException("Não foi possível usar o certificado digital", ex);
        }
    }
}
