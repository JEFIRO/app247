package com.jefiro.app247.infra.service.plataforma;

import com.jefiro.app247.domain.model.AuditLog;
import com.jefiro.app247.domain.model.Empresa;
import com.jefiro.app247.domain.model.dto.plataforma.PlataformaAtividadeResponse;
import com.jefiro.app247.domain.model.dto.plataforma.PlataformaEmpresaDetalheResponse;
import com.jefiro.app247.domain.model.dto.plataforma.PlataformaEmpresaResponse;
import com.jefiro.app247.domain.model.dto.plataforma.PlataformaResumoResponse;
import com.jefiro.app247.domain.model.dto.plataforma.PlataformaTerminalResponse;
import com.jefiro.app247.domain.model.dto.plataforma.PlataformaUsuarioResponse;
import com.jefiro.app247.domain.model.enum_type.order.OrderStatus;
import com.jefiro.app247.domain.model.enum_type.TelemetryAlertStatus;
import com.jefiro.app247.infra.exception.ApiBusinessException;
import com.jefiro.app247.infra.repository.AuditLogRepository;
import com.jefiro.app247.infra.repository.CondominioRepository;
import com.jefiro.app247.infra.repository.EmpresaRepository;
import com.jefiro.app247.infra.repository.OrderRepository;
import com.jefiro.app247.infra.repository.PlataformaContagem;
import com.jefiro.app247.infra.repository.TerminalRepository;
import com.jefiro.app247.infra.repository.TerminalTelemetryAlertRepository;
import com.jefiro.app247.infra.repository.UserRepository;
import com.jefiro.app247.infra.service.PagePolicy;
import com.jefiro.app247.infra.service.TelemetryThresholds;
import com.jefiro.app247.infra.service.TimePolicy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Consultas do dono da plataforma. É o único lugar que lê dados de todos os tenants: por isso não
 * usa EmpresaContext e só é alcançável pelas rotas /plataforma/** (ROLE_PLATAFORMA).
 */
@Service
public class PlataformaConsultaService {
    private static final Set<String> EMPRESA_SORTS = Set.of("nomeFantasia", "razaoSocial", "dataCadastro", "ativo");
    private static final Set<String> USUARIO_SORTS = Set.of("nome", "email", "createdAt", "ultimoLogin", "role");
    private static final Set<String> TERMINAL_SORTS = Set.of("nome", "lastPing", "ativo");

    @Autowired private EmpresaRepository empresaRepository;
    @Autowired private CondominioRepository condominioRepository;
    @Autowired private TerminalRepository terminalRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private TerminalTelemetryAlertRepository alertRepository;
    @Autowired private AuditLogRepository auditLogRepository;
    @Autowired private TelemetryThresholds thresholds;

    @Transactional(readOnly = true)
    public PlataformaResumoResponse resumo() {
        Instant now = Instant.now();
        long total = empresaRepository.count();
        long ativas = empresaRepository.countByAtivoTrue();
        long encerradas = empresaRepository.countByEncerradaEmIsNotNull();

        long terminaisAtivos = terminalRepository.countByAtivoTrue();
        long online = terminalRepository.countByAtivoTrueAndLastPingGreaterThanEqual(onlineAfter(now));

        return new PlataformaResumoResponse(
                now,
                new PlataformaResumoResponse.Empresas(total, ativas, Math.max(0, total - ativas - encerradas), encerradas),
                condominioRepository.countByAtivoTrue(),
                new PlataformaResumoResponse.Terminais(terminaisAtivos, online, Math.max(0, terminaisAtivos - online)),
                new PlataformaResumoResponse.Usuarios(userRepository.count(), userRepository.countByAtivoTrue()),
                vendas(diasAte(now, 1)),
                vendas(diasAte(now, 30)),
                alertRepository.countByStatus(TelemetryAlertStatus.ACTIVE));
    }

    @Transactional(readOnly = true)
    public Page<PlataformaEmpresaResponse> empresas(String busca, Boolean ativo, Pageable pageable) {
        Page<Empresa> page = empresaRepository.buscarParaPlataforma(like(busca), ativo,
                PagePolicy.sanitize(pageable, Sort.by("nomeFantasia"), EMPRESA_SORTS, "Ordenação de empresas inválida"));
        List<String> ids = page.map(Empresa::getId).getContent();
        if (ids.isEmpty()) return page.map(empresa -> null);

        Instant now = Instant.now();
        Metricas metricas = metricas(ids, now);
        return page.map(empresa -> toResponse(empresa, metricas));
    }

    @Transactional(readOnly = true)
    public PlataformaEmpresaDetalheResponse empresa(String empresaId) {
        Empresa empresa = empresaRepository.findById(empresaId).orElseThrow(PlataformaConsultaService::empresaNaoEncontrada);
        Instant now = Instant.now();
        Metricas metricas = metricas(List.of(empresaId), now);

        Map<String, Long> terminaisPorCondominio = condominioRepository.contarTerminaisPorCondominio(empresaId).stream()
                .collect(Collectors.toMap(PlataformaContagem.PorCondominio::getCondominioId,
                        PlataformaContagem.PorCondominio::getTotal));
        var condominios = condominioRepository.findAllByEmpresaIdOrderByNome(empresaId).stream()
                .map(c -> new PlataformaEmpresaDetalheResponse.Condominio(c.getIdCondominio(), c.getNome(),
                        Boolean.TRUE.equals(c.getAtivo()), terminaisPorCondominio.getOrDefault(c.getIdCondominio(), 0L)))
                .toList();

        Instant onlineAfter = onlineAfter(now);
        var terminais = terminalRepository.buscarParaPlataforma(empresaId, null,
                        PageRequest.of(0, PagePolicy.MAX_PAGE_SIZE, Sort.by("nome")))
                .map(t -> PlataformaTerminalResponse.from(t, onlineAfter))
                .getContent();

        return new PlataformaEmpresaDetalheResponse(toResponse(empresa, metricas), condominios, terminais);
    }

    @Transactional(readOnly = true)
    public Page<PlataformaTerminalResponse> terminais(String empresaId, Boolean ativo, Pageable pageable) {
        Instant onlineAfter = onlineAfter(Instant.now());
        return terminalRepository.buscarParaPlataforma(blankToNull(empresaId), ativo,
                        PagePolicy.sanitize(pageable, Sort.by("nome"), TERMINAL_SORTS, "Ordenação de terminais inválida"))
                .map(t -> PlataformaTerminalResponse.from(t, onlineAfter));
    }

    @Transactional(readOnly = true)
    public Page<PlataformaUsuarioResponse> usuarios(String empresaId, String busca, Pageable pageable) {
        return userRepository.buscarParaPlataforma(blankToNull(empresaId), like(busca),
                        PagePolicy.sanitize(pageable, Sort.by("nome"), USUARIO_SORTS, "Ordenação de usuários inválida"))
                .map(PlataformaUsuarioResponse::from);
    }

    @Transactional(readOnly = true)
    public Page<PlataformaAtividadeResponse> atividade(Pageable pageable) {
        Pageable page = PageRequest.of(Math.max(pageable.getPageNumber(), 0),
                Math.min(Math.max(pageable.getPageSize(), 1), PagePolicy.MAX_PAGE_SIZE));
        return auditLogRepository.findAllByActorTypeOrderByCreatedAtDesc(PlataformaAcaoService.ACTOR_TYPE, page)
                .map(PlataformaConsultaService::toAtividade);
    }

    private Metricas metricas(Collection<String> ids, Instant now) {
        TimePolicy.DateRange trintaDias = diasAte(now, 30);
        return new Metricas(
                porEmpresa(condominioRepository.contarPorEmpresa(ids)),
                porEmpresa(terminalRepository.contarAtivosPorEmpresa(ids)),
                porEmpresa(terminalRepository.contarOnlinePorEmpresa(ids, onlineAfter(now))),
                porEmpresa(userRepository.contarPorEmpresa(ids)),
                orderRepository.summarizeSalesPorEmpresa(ids, OrderStatus.PROCESSED, trintaDias.from(), trintaDias.to())
                        .stream().collect(Collectors.toMap(PlataformaContagem.VendasPorEmpresa::getEmpresaId, v -> v)));
    }

    private PlataformaEmpresaResponse toResponse(Empresa e, Metricas m) {
        PlataformaContagem.VendasPorEmpresa vendas = m.vendas().get(e.getId());
        return new PlataformaEmpresaResponse(
                e.getId(), e.getNomeFantasia(), e.getRazaoSocial(), e.getCnpj(), e.getEmail(), e.getTelefone(),
                e.getCidade(), e.getEstado(), Boolean.TRUE.equals(e.getAtivo()), e.getEncerradaEm(), e.getDataCadastro(),
                m.condominios().getOrDefault(e.getId(), 0L),
                m.terminaisAtivos().getOrDefault(e.getId(), 0L),
                m.terminaisOnline().getOrDefault(e.getId(), 0L),
                m.usuarios().getOrDefault(e.getId(), 0L),
                vendas != null ? vendas.getQuantidade() : 0L,
                vendas != null ? vendas.getFaturamento() : BigDecimal.ZERO);
    }

    private PlataformaResumoResponse.Vendas vendas(TimePolicy.DateRange range) {
        OrderRepository.SalesAggregation agg = orderRepository.summarizeSalesPlataforma(
                OrderStatus.PROCESSED, range.from(), range.to());
        return new PlataformaResumoResponse.Vendas(
                agg.getQuantidadeVendas() != null ? agg.getQuantidadeVendas() : 0L,
                agg.getFaturamento() != null ? agg.getFaturamento() : BigDecimal.ZERO);
    }

    /** Dia operacional (America/Sao_Paulo), mesma regra do dashboard da Empresa. */
    private static TimePolicy.DateRange diasAte(Instant now, int dias) {
        LocalDate hoje = now.atZone(TimePolicy.DISPLAY_ZONE).toLocalDate();
        return TimePolicy.range(hoje.minusDays(dias - 1L), hoje);
    }

    private Instant onlineAfter(Instant now) {
        return now.minusSeconds(thresholds.getOfflineSeconds());
    }

    private static Map<String, Long> porEmpresa(List<PlataformaContagem.PorEmpresa> rows) {
        return rows.stream().collect(Collectors.toMap(PlataformaContagem.PorEmpresa::getEmpresaId,
                PlataformaContagem.PorEmpresa::getTotal));
    }

    private static PlataformaAtividadeResponse toAtividade(AuditLog log) {
        Empresa empresa = log.getEmpresa();
        return new PlataformaAtividadeResponse(log.getId(), empresa.getId(), empresa.getNomeFantasia(),
                log.getAction(), log.getEntityType(), log.getEntityId(), log.getMetadata(), log.getCreatedAt());
    }

    private static String like(String busca) {
        String value = blankToNull(busca);
        if (value == null) return null;
        String escaped = value.toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + escaped + "%";
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    static ApiBusinessException empresaNaoEncontrada() {
        return new ApiBusinessException(HttpStatus.NOT_FOUND, "COMPANY_NOT_FOUND", "Empresa não encontrada");
    }

    private record Metricas(Map<String, Long> condominios, Map<String, Long> terminaisAtivos,
                            Map<String, Long> terminaisOnline, Map<String, Long> usuarios,
                            Map<String, PlataformaContagem.VendasPorEmpresa> vendas) {
    }
}
