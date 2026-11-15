package com.jefiro.app247.infra.service;

import com.jefiro.app247.domain.model.SugestaoProduto;
import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.domain.model.dto.sugestao.SugestaoProdutoContracts.*;
import com.jefiro.app247.domain.model.enum_type.StatusSugestaoProduto;
import com.jefiro.app247.infra.exception.ApiBusinessException;
import com.jefiro.app247.infra.repository.CondominioRepository;
import com.jefiro.app247.infra.repository.SugestaoProdutoRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

/**
 * Sugestões de produto: o morador só informa o nome; o operador vê os nomes agrupados por condomínio
 * e marca o grupo para organização interna. Nenhuma decisão volta para o morador.
 */
@Service
public class SugestaoProdutoService {
    static final int LIMITE_POR_DIA = 20;
    private static final int MAX_GRUPOS = 200;

    @Autowired private SugestaoProdutoRepository sugestoes;
    @Autowired private CondominioRepository condominios;

    /** {@code morador} já foi validado pelo App Cliente (empresa e condomínio ativos do JWT). */
    @Transactional
    public SugestaoResponse registrar(User morador, SugestaoRequest request) {
        String nome = limpar(request.nome());
        String normalizado = normalizar(nome);
        if (normalizado.length() < 2) {
            throw new ApiBusinessException(HttpStatus.BAD_REQUEST, "SUGGESTION_NAME_INVALID", "Informe o nome do produto");
        }
        String condominioId = morador.getCondominio().getIdCondominio();
        // Repetir a mesma sugestão não conta duas vezes; o morador recebe a mesma confirmação.
        if (sugestoes.existsByUserIdUserAndCondominioIdCondominioAndNomeNormalizado(
                morador.getIdUser(), condominioId, normalizado)) {
            return new SugestaoResponse(true);
        }
        if (sugestoes.countByUserIdUserAndCreatedAtAfter(morador.getIdUser(), Instant.now().minus(Duration.ofDays(1)))
                >= LIMITE_POR_DIA) {
            throw new ApiBusinessException(HttpStatus.TOO_MANY_REQUESTS, "SUGGESTION_LIMIT_REACHED",
                    "Você já enviou muitas sugestões hoje. Tente novamente amanhã.");
        }
        String empresaId = morador.getEmpresa().getId();
        SugestaoProduto sugestao = new SugestaoProduto();
        sugestao.setEmpresa(morador.getEmpresa());
        sugestao.setCondominio(morador.getCondominio());
        sugestao.setUser(morador);
        sugestao.setNome(nome);
        sugestao.setNomeNormalizado(normalizado);
        sugestao.setStatus(sugestoes
                .findFirstByEmpresaIdAndCondominioIdCondominioAndNomeNormalizadoOrderByUpdatedAtDesc(
                        empresaId, condominioId, normalizado)
                .map(SugestaoProduto::getStatus)
                .orElse(StatusSugestaoProduto.PENDENTE));
        // Dois envios simultâneos do mesmo morador: a unique key mantém um registro só e o segundo falha.
        sugestoes.save(sugestao);
        return new SugestaoResponse(true);
    }

    @Transactional(readOnly = true)
    public List<SugestaoGrupoResponse> listar(String condominioId, StatusSugestaoProduto status) {
        String empresaId = EmpresaContext.require();
        String filtro = condominioId == null || condominioId.isBlank() ? null : condominioId;
        if (filtro != null) exigirCondominio(filtro, empresaId);
        return sugestoes.findGrupos(empresaId, filtro, status, PageRequest.of(0, MAX_GRUPOS));
    }

    @Transactional
    public SugestaoStatusResponse alterarStatus(SugestaoStatusRequest request) {
        String empresaId = EmpresaContext.require();
        exigirCondominio(request.condominioId(), empresaId);
        int atualizadas = sugestoes.updateStatusGrupo(empresaId, request.condominioId(),
                request.nomeNormalizado(), request.status(), Instant.now());
        if (atualizadas == 0) {
            throw new ApiBusinessException(HttpStatus.NOT_FOUND, "SUGGESTION_NOT_FOUND", "Sugestão não encontrada");
        }
        return new SugestaoStatusResponse(atualizadas, request.status());
    }

    private void exigirCondominio(String condominioId, String empresaId) {
        condominios.findByIdCondominioAndEmpresaId(condominioId, empresaId)
                .orElseThrow(() -> new ApiBusinessException(HttpStatus.NOT_FOUND, "CONDOMINIUM_NOT_FOUND",
                        "Condomínio não encontrado"));
    }

    static String limpar(String nome) {
        return nome == null ? "" : nome.strip().replaceAll("\\s+", " ");
    }

    /** "  Leite SEM lactose " e "leite sem lactóse" caem no mesmo grupo. */
    static String normalizar(String nome) {
        String semAcento = Normalizer.normalize(limpar(nome), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return semAcento.toLowerCase(Locale.ROOT);
    }
}
