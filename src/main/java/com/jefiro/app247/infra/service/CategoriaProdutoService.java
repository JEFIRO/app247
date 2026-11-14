package com.jefiro.app247.infra.service;

import com.jefiro.app247.domain.model.CategoriaProduto;
import com.jefiro.app247.domain.model.Empresa;
import com.jefiro.app247.domain.model.dto.categoria.CategoriaProdutoRequest;
import com.jefiro.app247.domain.model.dto.categoria.CategoriaProdutoResponse;
import com.jefiro.app247.domain.model.dto.categoria.CategoriasProdutoResponse;
import com.jefiro.app247.infra.repository.CategoriaProdutoRepository;
import com.jefiro.app247.infra.repository.EmpresaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * Categorias de produto da Empresa e a margem de cada uma. Toda Empresa começa com cinco categorias;
 * as demais o cliente cadastra.
 */
@Service
public class CategoriaProdutoService {
    public static final List<String> PADRAO = List.of("Bebidas", "Salgados", "Doces", "Gelados", "Mercearia");
    private static final BigDecimal CEM = BigDecimal.valueOf(100);
    private static final BigDecimal MARGEM_MAXIMA = BigDecimal.valueOf(1000);

    /** Nomes da antiga lista fixa: planilhas e apps antigos ainda mandam esses códigos. */
    private static final Map<String, String> LEGADO = Map.ofEntries(
            Map.entry("BEBIDA", "Bebidas"), Map.entry("SALGADINHOS", "Salgados"), Map.entry("PETISCOS", "Salgados"),
            Map.entry("DOCES", "Doces"), Map.entry("CONGELADOS", "Gelados"), Map.entry("ALIMENTOS", "Mercearia"),
            Map.entry("GRAOS", "Mercearia"), Map.entry("MASSAS", "Mercearia"), Map.entry("ENLATADOS", "Mercearia"),
            Map.entry("MATINAIS", "Mercearia"), Map.entry("TEMPEROS", "Mercearia"), Map.entry("LIMPEZA", "Limpeza"),
            Map.entry("HIGIENE", "Higiene"), Map.entry("PADARIA", "Padaria"), Map.entry("LATICINIOS", "Laticínios"),
            Map.entry("FRUTAS", "Frutas"), Map.entry("VERDURAS", "Verduras"), Map.entry("LEGUMES", "Legumes"),
            Map.entry("CARNES", "Carnes"), Map.entry("FRIOS", "Frios"), Map.entry("UTILIDADES", "Utilidades"),
            Map.entry("PET", "Pet"), Map.entry("INFANTIL", "Infantil"), Map.entry("ELETRONICOS", "Eletrônicos"),
            Map.entry("PAPELARIA", "Papelaria"), Map.entry("DESCARTAVEIS", "Descartáveis"), Map.entry("OUTROS", "Outros"));

    private final CategoriaProdutoRepository repository;
    private final EmpresaRepository empresaRepository;
    private final AuditLogService auditLogService;

    public CategoriaProdutoService(CategoriaProdutoRepository repository, EmpresaRepository empresaRepository,
                                   AuditLogService auditLogService) {
        this.repository = repository;
        this.empresaRepository = empresaRepository;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public CategoriasProdutoResponse listar() {
        Empresa empresa = empresaAtual();
        garantirPadrao(empresa);
        Map<String, Long> totais = new HashMap<>();
        for (Object[] linha : repository.contarProdutos(empresa.getId())) totais.put((String) linha[0], (Long) linha[1]);
        List<CategoriaProdutoResponse> categorias = repository.findByEmpresaIdOrderByNomeAsc(empresa.getId()).stream()
                .map(c -> CategoriaProdutoResponse.from(c, totais.getOrDefault(c.getId(), 0L))).toList();
        return new CategoriasProdutoResponse(categorias, empresa.isNaoReduzirPreco());
    }

    @Transactional
    public CategoriaProdutoResponse criar(CategoriaProdutoRequest request) {
        Empresa empresa = empresaAtual();
        garantirPadrao(empresa);
        CategoriaProduto categoria = new CategoriaProduto(empresa, nomeValido(empresa.getId(), request.nome(), null));
        categoria.setMargemPercentual(margemValida(request.margemPercentual()));
        if (request.ativo() != null) categoria.setAtivo(request.ativo());
        categoria = repository.saveAndFlush(categoria);
        auditLogService.record(empresa, "CATEGORIA_PRODUTO_CRIADA", "CategoriaProduto", categoria.getId(), null,
                snapshot(categoria), Map.of());
        return CategoriaProdutoResponse.from(categoria, 0);
    }

    @Transactional
    public CategoriaProdutoResponse atualizar(String id, CategoriaProdutoRequest request) {
        Empresa empresa = empresaAtual();
        CategoriaProduto categoria = categoria(empresa.getId(), id);
        Map<String, Object> antes = snapshot(categoria);
        if (request.nome() != null) categoria.setNome(nomeValido(empresa.getId(), request.nome(), categoria.getId()));
        if (Boolean.TRUE.equals(request.semMargem())) categoria.setMargemPercentual(null);
        else if (request.margemPercentual() != null) categoria.setMargemPercentual(margemValida(request.margemPercentual()));
        if (request.ativo() != null) categoria.setAtivo(request.ativo());
        categoria = repository.saveAndFlush(categoria);
        auditLogService.record(empresa, "CATEGORIA_PRODUTO_ALTERADA", "CategoriaProduto", categoria.getId(), antes,
                snapshot(categoria), Map.of());
        return CategoriaProdutoResponse.from(categoria, repository.contarProdutosDaCategoria(categoria.getId()));
    }

    /** Só apaga categoria vazia; com produtos, o caminho é desativar. */
    @Transactional
    public void remover(String id) {
        Empresa empresa = empresaAtual();
        CategoriaProduto categoria = categoria(empresa.getId(), id);
        long produtos = repository.contarProdutosDaCategoria(categoria.getId());
        if (produtos > 0) {
            throw new IllegalStateException("A categoria tem " + produtos
                    + (produtos == 1 ? " produto" : " produtos") + ". Mude os produtos de categoria ou desative-a.");
        }
        repository.delete(categoria);
        auditLogService.record(empresa, "CATEGORIA_PRODUTO_REMOVIDA", "CategoriaProduto", categoria.getId(),
                snapshot(categoria), null, Map.of());
    }

    @Transactional
    public CategoriasProdutoResponse definirNaoReduzirPreco(boolean naoReduzir) {
        Empresa empresa = empresaAtual();
        boolean antes = empresa.isNaoReduzirPreco();
        empresa.setNaoReduzirPreco(naoReduzir);
        empresaRepository.saveAndFlush(empresa);
        auditLogService.record(empresa, "REGRA_PRECO_ALTERADA", "Empresa", empresa.getId(),
                Map.of("naoReduzirPreco", antes), Map.of("naoReduzirPreco", naoReduzir), Map.of());
        return listar();
    }

    /** Cria as cinco categorias iniciais na primeira vez que a Empresa precisa delas. */
    @Transactional
    public void garantirPadrao(Empresa empresa) {
        if (repository.existsByEmpresaId(empresa.getId())) return;
        for (String nome : PADRAO) repository.save(new CategoriaProduto(empresa, nome));
        repository.flush();
    }

    /** Aceita o id, o nome (sem diferenciar maiúsculas) ou um código da lista antiga (ex.: BEBIDA). */
    @Transactional
    public Optional<CategoriaProduto> resolver(Empresa empresa, String valor) {
        if (valor == null || valor.isBlank()) return Optional.empty();
        garantirPadrao(empresa);
        String v = valor.trim();
        Optional<CategoriaProduto> achada = repository.findByIdAndEmpresaId(v, empresa.getId());
        if (achada.isEmpty()) achada = repository.findFirstByEmpresaIdAndNomeIgnoreCase(empresa.getId(), v);
        String legado = LEGADO.get(v.toUpperCase(Locale.ROOT));
        if (achada.isEmpty() && legado != null) {
            achada = repository.findFirstByEmpresaIdAndNomeIgnoreCase(empresa.getId(), legado);
        }
        return achada;
    }

    /** Filtro por categoria vindo de URL: id, nome ou código antigo (BEBIDA vira "Bebidas"). */
    public static String filtro(String valor) {
        if (valor == null || valor.isBlank()) return null;
        String v = valor.trim();
        return LEGADO.getOrDefault(v.toUpperCase(Locale.ROOT), v);
    }

    /** Para atribuir a um produto: precisa existir e estar ativa. */
    @Transactional
    public CategoriaProduto exigirAtiva(Empresa empresa, String valor) {
        CategoriaProduto categoria = resolver(empresa, valor)
                .orElseThrow(() -> new IllegalArgumentException("Categoria não encontrada: " + valor));
        if (!categoria.isAtivo()) throw new IllegalArgumentException("A categoria " + categoria.getNome() + " está desativada");
        return categoria;
    }

    /** Planilha: categoria que ainda não existe é criada com o nome da planilha. */
    @Transactional
    public CategoriaProduto resolverOuCriar(Empresa empresa, String valor) {
        return resolver(empresa, valor).orElseGet(() -> {
            String nome = valor.trim();
            if (nome.length() > 60) throw new IllegalArgumentException("Nome de categoria com mais de 60 caracteres");
            return repository.saveAndFlush(new CategoriaProduto(empresa, nome));
        });
    }

    /** Sugestão pelo NCM da nota, entre as categorias ativas da Empresa. */
    @Transactional
    public Optional<CategoriaProduto> sugerirPorNcm(Empresa empresa, String ncm) {
        garantirPadrao(empresa);
        for (String nome : nomesPorNcm(ncm)) {
            var achada = repository.findFirstByEmpresaIdAndNomeIgnoreCase(empresa.getId(), nome)
                    .filter(CategoriaProduto::isAtivo);
            if (achada.isPresent()) return achada;
        }
        return Optional.empty();
    }

    static List<String> nomesPorNcm(String ncm) {
        String n = ncm == null ? "" : ncm.replaceAll("\\D", "");
        String cap = n.length() >= 2 ? n.substring(0, 2) : "";
        String pos = n.length() >= 4 ? n.substring(0, 4) : "";
        if (cap.equals("22")) return List.of("Bebidas", "Mercearia");
        if (pos.equals("2105")) return List.of("Gelados", "Doces", "Mercearia");
        if (Set.of("1704", "1806", "1905").contains(pos)) return List.of("Doces", "Mercearia");
        if (Set.of("2005", "2008").contains(pos)) return List.of("Salgados", "Mercearia");
        if (Set.of("3402", "3808").contains(pos)) return List.of("Limpeza", "Mercearia");
        if (Set.of("3401", "3305", "3306", "3307", "4818", "9603").contains(pos)) return List.of("Higiene", "Mercearia");
        if (Set.of("0401", "0402", "0403", "0404", "0405", "0406").contains(pos)) return List.of("Laticínios", "Mercearia");
        if (cap.equals("02") || pos.equals("1601")) return List.of("Frios", "Carnes", "Mercearia");
        return List.of("Mercearia");
    }

    /**
     * Preço de venda pela margem: custo de uma unidade + margem, arredondado para cima nos
     * 10 centavos (ex.: custo 4,10 com 30% = 5,33, vira 5,40). Sem margem, não há sugestão.
     */
    public static BigDecimal precoComMargem(BigDecimal custoUnitario, BigDecimal margemPercentual) {
        if (custoUnitario == null || margemPercentual == null || custoUnitario.signum() <= 0) return null;
        BigDecimal preco = custoUnitario.multiply(BigDecimal.ONE.add(margemPercentual.divide(CEM, 6, RoundingMode.HALF_UP)));
        return preco.setScale(1, RoundingMode.CEILING).setScale(2, RoundingMode.UNNECESSARY);
    }

    private String nomeValido(String empresaId, String nome, String idAtual) {
        String n = nome == null ? "" : nome.trim().replaceAll("\\s+", " ");
        if (n.isEmpty()) throw new IllegalArgumentException("Informe o nome da categoria");
        if (n.length() > 60) throw new IllegalArgumentException("O nome da categoria pode ter até 60 caracteres");
        repository.findFirstByEmpresaIdAndNomeIgnoreCase(empresaId, n)
                .filter(c -> !c.getId().equals(idAtual))
                .ifPresent(c -> { throw new IllegalStateException("Já existe a categoria " + c.getNome()); });
        return n;
    }

    private static BigDecimal margemValida(BigDecimal margem) {
        if (margem == null) return null;
        if (margem.signum() < 0 || margem.compareTo(MARGEM_MAXIMA) > 0) {
            throw new IllegalArgumentException("A margem deve ficar entre 0% e 1000%");
        }
        return margem.setScale(2, RoundingMode.HALF_UP);
    }

    private CategoriaProduto categoria(String empresaId, String id) {
        return repository.findByIdAndEmpresaId(id, empresaId)
                .orElseThrow(() -> new NoSuchElementException("Categoria não encontrada"));
    }

    private Empresa empresaAtual() {
        return empresaRepository.findById(EmpresaContext.require())
                .orElseThrow(() -> new NoSuchElementException("Empresa não encontrada"));
    }

    private static Map<String, Object> snapshot(CategoriaProduto c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("nome", c.getNome());
        m.put("margemPercentual", c.getMargemPercentual() == null ? null : c.getMargemPercentual().toPlainString());
        m.put("ativo", c.isAtivo());
        return m;
    }
}
