package com.jefiro.app247.infra.service;

import java.net.URI;

/** Envia um envelope SOAP 1.2 à SEFAZ autenticando com o certificado A1 (TLS mútuo). */
public interface SefazTransporte {
    String enviar(URI url, String soapAction, String envelope, CertificadoA1 certificado);
}
