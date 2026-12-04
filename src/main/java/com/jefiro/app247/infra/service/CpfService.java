package com.jefiro.app247.infra.service;

import com.jefiro.app247.infra.exception.ApiBusinessException;
import com.jefiro.app247.infra.validation.DocumentoBr;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class CpfService {
    public String normalize(String value) {
        return value == null ? "" : value.replaceAll("\\D", "");
    }

    public String requireValid(String value) {
        String cpf = normalize(value);
        if (!isValid(cpf)) {
            throw new ApiBusinessException(HttpStatus.BAD_REQUEST, "INVALID_CPF", "Confira o CPF informado.");
        }
        return cpf;
    }

    public boolean isValid(String cpf) {
        return cpf != null && cpf.matches("\\d{11}") && DocumentoBr.cpfValido(cpf);
    }
}
