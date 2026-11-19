package com.jefiro.app247.infra.service;

import com.jefiro.app247.domain.model.*;
import com.jefiro.app247.domain.model.auth.User;
import com.jefiro.app247.domain.model.dto.notafiscal.ChaveAcessoResponse;
import com.jefiro.app247.domain.model.dto.notafiscal.NotaFiscalEntradaResponse;
import com.jefiro.app247.domain.model.dto.notafiscal.NotaFiscalItemRequest;
import com.jefiro.app247.domain.model.dto.notafiscal.ValidadeLoteResponse;
import com.jefiro.app247.domain.model.enum_type.*;
import com.jefiro.app247.infra.event.ProdutoCatalogChangedEvent;
import com.jefiro.app247.infra.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Entrada de mercadoria pela NF-e do fornecedor: lê o XML, casa cada item com o catálogo
 * (EAN ou código do fornecedor), deixa o administrador revisar e, ao confirmar, cria os
 * produtos novos e lança ENTRADA no estoque central.
 */
@Service
public class NotaFiscalEntradaService {
    private static final long MAX_XML_BYTES = 2 * 1024 * 1024;
    private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    @Autowired private NfeXmlParser parser;
    @Autowired private NotaFiscalEntradaLoteRepository loteRepository;
    @Autowired private FatorConversaoFornecedorRepository fatorRepository;
    @Autowired private NfeDistribuicaoGateway sefaz;
    @Autowired private NotaFiscalEntradaRepository notaRepository;
    @Autowired private ProdutoRepository produtoRepository;
    @Autowired private ProdutoCodigoBarrasRepository barcodeRepository;
    @Autowired private EstoqueEmpresaRepository estoqueRepository;
    @Autowired private MovimentacaoEstoqueRepository movimentoRepository;
    @Autowired private EmpresaRepository empresaRepository;
    @Autowired private AuditLogService auditLogService;
    @Autowired private ApplicationEventPublisher eventPublisher;
    @Autowired private CategoriaProdutoService categoriaService;
    @Autowired private EstoqueCondominioRepository estoqueCondominioRepository;

    @Transactional(readOnly = true)
    public ChaveAcessoResponse consultarChave(String valor) {
        String empresaId = EmpresaContext.require();
        ChaveAcessoNfe chave = ChaveAcessoNfe.parse(valor);
        Empresa empresa = empresaRepository.getReferenceById(empresaId);
        var concluida = notaRepository.findFirstByEmpresaIdAndChaveAndStatusOrderByCreatedAtDesc(
                empresaId, chave.chave(), NotaFiscalEntradaStatus.CONCLUIDA);
        var rascunho = notaRepository.findFirstByEmpresaIdAndChaveAndStatusOrderByCreatedAtDesc(
                empresaId, chave.chave(), NotaFiscalEntradaStatus.VALIDADA);
        var nota = concluida.or(() -> rascunho).orElse(null);
        boolean sefazDisponivel = sefaz.disponivel(empresa);
        String mensagem;
        if (concluida.isPresent()) mensagem = "Esta NF-e já foi importada";
        else if (rascunho.isPresent()) mensagem = "Esta NF-e já foi lida e aguarda confirmação";
        else if (sefazDisponivel) mensagem = "Pronta para buscar na SEFAZ";
        else mensagem = "Envie o XML desta NF-e para ver os itens";
        return new ChaveAcessoResponse(chave.chave(), chave.uf(), chave.anoMes(), chave.cnpjEmitente(),
                chave.modelo(), chave.serie(), chave.numero(), nota == null ? null : nota.getId(),
                nota == null ? null : nota.getStatus().name(), sefazDisponivel, mensagem);
    }

    @Transactional
    public NotaFiscalEntradaResponse importarXml(MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("Selecione o XML da NF-e");
        if (file.getSize() > MAX_XML_BYTES) throw new IllegalArgumentException("O XML excede o limite de 2 MB");
        String nome = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        if (!nome.endsWith(".xml")) throw new IllegalArgumentException("Formato não suportado. Envie o arquivo .xml da NF-e");
        return registrar(file.getBytes(), "XML", null);
    }

    @Transactional
    public NotaFiscalEntradaResponse importarPorChave(String valor) {
        String empresaId = EmpresaContext.require();
        ChaveAcessoNfe chave = ChaveAcessoNfe.parse(valor);
        Empresa empresa = empresaRepository.getReferenceById(empresaId);
        if (!sefaz.disponivel(empresa)) {
            throw new IllegalStateException("Busca na SEFAZ indisponível: cadastre o certificado A1 da Empresa ou envie o XML");
        }
        byte[] xml = sefaz.baixarXml(empresa, chave.chave())
                .orElseThrow(() -> new NoSuchElementException("A SEFAZ não retornou o XML desta NF-e"));
        return registrar(xml, "SEFAZ", chave.chave());
    }

    @Transactional(readOnly = true)
    public NotaFiscalEntradaResponse buscar(String id) {
        return NotaFiscalEntradaResponse.from(nota(id));
    }

    @Transactional
    public NotaFiscalEntradaResponse ajustarItem(String notaId, String itemId, NotaFiscalItemRequest request) {
        String empresaId = EmpresaContext.require();
        NotaFiscalEntrada nota = notaRepository.findForUpdate(notaId, empresaId)
                .orElseThrow(() -> new NoSuchElementException("NF-e não encontrada"));
        if (nota.getStatus() != NotaFiscalEntradaStatus.VALIDADA) {
            throw new IllegalStateException("Esta NF-e já foi importada");
        }
        NotaFiscalEntradaItem item = nota.getItens().stream().filter(i -> i.getId().equals(itemId)).findFirst()
                .orElseThrow(() -> new NoSuchElementException("Item da NF-e não encontrado"));
        if (request.acao() != null) {
            NotaFiscalItemAcao acao = NotaFiscalItemAcao.valueOf(request.acao().toUpperCase(Locale.ROOT));
            // Trocar entre vincular e criar descarta o preço decidido para a outra opção.
            if (acao != item.getAcao()) usarMargem(item);
            item.setAcao(acao);
        }
        if (item.getAcao() == NotaFiscalItemAcao.VINCULAR) {
            if (request.produtoId() != null) {
                Produto produto = produtoRepository.findByIdProdutoAndEmpresaId(request.produtoId(), empresaId)
                        .orElseThrow(() -> new IllegalArgumentException("Produto não pertence à empresa atual"));
                if (item.getProduto() == null || !produto.getIdProduto().equals(item.getProduto().getIdProduto())) {
                    usarMargem(item);
                }
                item.setProduto(produto);
            }
        } else {
            item.setProduto(null);
            item.setPrecoAtual(null);
            if (request.nomeProduto() != null) item.setNomeProduto(limitar(request.nomeProduto().trim(), 180));
            if (request.categoria() != null) {
                item.setCategoria(categoriaService.exigirAtiva(nota.getEmpresa(), request.categoria()));
            }
        }
        if (Boolean.TRUE.equals(request.usarMargem())) usarMargem(item);
        if (request.precoVenda() != null) {
            if (request.precoVenda().signum() <= 0) throw new IllegalArgumentException("O preço de venda deve ser maior que zero");
            item.setPrecoVenda(MoneyPolicy.persistence(request.precoVenda()));
            item.setPrecoAutomatico(false);
        }
        if (request.fatorConversao() != null) {
            BigDecimal fator = EstoqueEmpresaService.quantidade(request.fatorConversao());
            if (fator.signum() <= 0) throw new IllegalArgumentException("A quantidade por embalagem deve ser maior que zero");
            if (fator.compareTo(item.getFatorConversao()) != 0) item.setFatorLembrado(false);
            item.setFatorConversao(fator);
            item.setFatorConfirmado(true);
        }
        precificar(item);
        avaliar(item);
        notaRepository.saveAndFlush(nota);
        return NotaFiscalEntradaResponse.from(nota);
    }

    /**
     * Lotes recebidos por NF-e que vencem nos próximos {@code dias} (e os vencidos há até 90 dias).
     * Por padrão, só de produtos com saldo no estoque central.
     */
    @Transactional(readOnly = true)
    public List<ValidadeLoteResponse> validades(int dias, boolean semEstoque) {
        if (dias < 0 || dias > 730) throw new IllegalArgumentException("Informe de 0 a 730 dias");
        String empresaId = EmpresaContext.require();
        LocalDate hoje = LocalDate.now(FUSO);
        Map<String, BigDecimal> saldos = new HashMap<>();
        List<ValidadeLoteResponse> lista = new ArrayList<>();
        for (NotaFiscalEntradaLote lote : loteRepository.validades(empresaId, hoje.minusDays(90), hoje.plusDays(dias))) {
            NotaFiscalEntradaItem item = lote.getItem();
            Produto produto = item.getProduto();
            BigDecimal saldo = saldos.computeIfAbsent(produto.getIdProduto(), pid -> estoqueRepository
                    .findByEmpresaIdAndProdutoIdProduto(empresaId, pid)
                    .map(EstoqueEmpresa::getQuantidade).orElse(BigDecimal.ZERO));
            if (!semEstoque && saldo.signum() <= 0) continue;
            long diasParaVencer = java.time.temporal.ChronoUnit.DAYS.between(hoje, lote.getDataValidade());
            // Um lote só, sem quantidade na nota: vale a entrada inteira do item.
            BigDecimal recebida = lote.getQuantidade() != null
                    ? lote.getQuantidade().multiply(item.getFatorConversao()).setScale(3, RoundingMode.HALF_UP)
                    : item.getLotes().size() == 1 ? item.getQuantidadeEntrada() : null;
            NotaFiscalEntrada nota = item.getNota();
            lista.add(new ValidadeLoteResponse(lote.getId(), produto.getIdProduto(), produto.getNome(),
                    lote.getNumeroLote(), lote.getDataFabricacao(), lote.getDataValidade(), diasParaVencer,
                    diasParaVencer < 0 ? "VENCIDO" : diasParaVencer <= 30 ? "VENCE_EM_BREVE" : "NO_PRAZO", recebida,
                    item.getUnidadeMedida().name(), saldo, nota.getId(), nota.getNumero(), nota.getEmitenteNome(),
                    nota.getProcessedAt()));
        }
        return lista;
    }

    @Transactional
    public NotaFiscalEntradaResponse confirmar(String id) {
        String empresaId = EmpresaContext.require();
        NotaFiscalEntrada nota = notaRepository.findForUpdate(id, empresaId)
                .orElseThrow(() -> new NoSuchElementException("NF-e não encontrada"));
        if (nota.getStatus() == NotaFiscalEntradaStatus.CONCLUIDA) return NotaFiscalEntradaResponse.from(nota);
        nota.getItens().forEach(this::avaliar);
        if (nota.getItens().stream().anyMatch(i -> i.getStatus() == NotaFiscalItemStatus.PENDENTE)) {
            throw new IllegalStateException("Resolva os itens pendentes antes de confirmar a NF-e");
        }
        if (notaRepository.findFirstByEmpresaIdAndChaveAndStatusOrderByCreatedAtDesc(
                empresaId, nota.getChave(), NotaFiscalEntradaStatus.CONCLUIDA).isPresent()) {
            throw new IllegalStateException("Esta NF-e já foi importada");
        }

        Empresa empresa = nota.getEmpresa();
        User usuario = usuarioAtual(empresaId);
        String motivo = limitar("NF-e " + nota.getNumero() + " · " + nota.getEmitenteNome(), 300);
        // Dois itens da mesma nota com o mesmo EAN viram um produto só.
        Map<String, Produto> criadosPorEan = new HashMap<>();
        int criados = 0;
        for (NotaFiscalEntradaItem item : nota.getItens()) {
            Produto produto = item.getProduto();
            if (item.getAcao() == NotaFiscalItemAcao.CRIAR) {
                produto = item.getEan() == null ? null : criadosPorEan.get(item.getEan());
                if (produto == null) produto = existente(empresaId, item).orElse(null);
                if (produto == null) {
                    produto = criarProduto(empresa, nota, item);
                    criados++;
                }
                if (item.getEan() != null) criadosPorEan.putIfAbsent(item.getEan(), produto);
                item.setProduto(produto);
            }
            else atualizarPreco(empresa, produto, item, nota);
            darEntrada(empresa, produto, item, nota, usuario, motivo);
            lembrarFator(empresa, nota, item);
            item.setStatus(NotaFiscalItemStatus.IMPORTADO);
            item.setMensagem("Entrada de " + item.getQuantidadeEntrada().stripTrailingZeros().toPlainString()
                    + " em " + produto.getNome());
        }
        nota.setStatus(NotaFiscalEntradaStatus.CONCLUIDA);
        nota.setChaveConcluida(nota.getChave());
        nota.setProdutosCriados(criados);
        nota.setEntradasLancadas(nota.getItens().size());
        nota.setProcessedAt(Instant.now());
        notaRepository.saveAndFlush(nota);
        auditLogService.record(empresa, "NFE_ENTRADA_CONFIRMADA", "NotaFiscalEntrada", nota.getId(),
                Map.of("status", "VALIDADA"), Map.of("status", "CONCLUIDA", "produtosCriados", criados,
                        "entradas", nota.getItens().size()), Map.of("chave", nota.getChave()));
        return NotaFiscalEntradaResponse.from(nota);
    }

    private NotaFiscalEntradaResponse registrar(byte[] xml, String origem, String chaveEsperada) {
        String empresaId = EmpresaContext.require();
        Empresa empresa = empresaRepository.findById(empresaId)
                .orElseThrow(() -> new NoSuchElementException("Empresa não encontrada"));
        NfeXmlParser.Nota lida = parser.ler(xml);
        String chave = lida.chave().chave();
        if (chaveEsperada != null && !chaveEsperada.equals(chave)) {
            throw new IllegalArgumentException("O XML recebido é de outra NF-e");
        }
        String cnpjEmpresa = digitos(empresa.getCnpj());
        if (lida.destinatarioDocumento() == null || !lida.destinatarioDocumento().equals(cnpjEmpresa)) {
            throw new IllegalArgumentException("Esta NF-e não foi emitida para o CNPJ da sua empresa");
        }
        if (notaRepository.findFirstByEmpresaIdAndChaveAndStatusOrderByCreatedAtDesc(
                empresaId, chave, NotaFiscalEntradaStatus.CONCLUIDA).isPresent()) {
            throw new IllegalStateException("Esta NF-e já foi importada");
        }
        // Reenviar o mesmo XML retoma a revisão em andamento em vez de duplicá-la.
        var rascunho = notaRepository.findFirstByEmpresaIdAndChaveAndStatusOrderByCreatedAtDesc(
                empresaId, chave, NotaFiscalEntradaStatus.VALIDADA);
        if (rascunho.isPresent()) return NotaFiscalEntradaResponse.from(rascunho.get());

        NotaFiscalEntrada nota = new NotaFiscalEntrada();
        nota.setEmpresa(empresa);
        nota.setChave(chave);
        nota.setModelo(lida.chave().modelo());
        nota.setNumero(lida.numero() == null ? lida.chave().numero() : lida.numero());
        nota.setSerie(lida.serie() == null ? lida.chave().serie() : lida.serie());
        nota.setEmitenteCnpj(lida.emitenteCnpj() == null ? lida.chave().cnpjEmitente() : lida.emitenteCnpj());
        nota.setEmitenteNome(lida.emitenteNome());
        nota.setDestinatarioDocumento(lida.destinatarioDocumento());
        nota.setDataEmissao(lida.dataEmissao());
        nota.setValorTotal(lida.valorTotal().setScale(2, RoundingMode.HALF_UP));
        nota.setOrigem(origem);
        nota.setHashXml(sha256(xml));
        nota.setStatus(NotaFiscalEntradaStatus.VALIDADA);
        nota.setCreatedBy(usuarioAtual(empresaId));
        for (NfeXmlParser.Item lido : lida.itens()) nota.getItens().add(item(empresa, nota, lido));
        nota = notaRepository.saveAndFlush(nota);
        auditLogService.record(empresa, "NFE_ENTRADA_LIDA", "NotaFiscalEntrada", nota.getId(), null,
                Map.of("chave", chave, "itens", nota.getItens().size(), "origem", origem), Map.of());
        return NotaFiscalEntradaResponse.from(nota);
    }

    private NotaFiscalEntradaItem item(Empresa empresa, NotaFiscalEntrada nota, NfeXmlParser.Item lido) {
        NotaFiscalEntradaItem item = new NotaFiscalEntradaItem();
        item.setEmpresa(empresa);
        item.setNota(nota);
        item.setNumeroItem(lido.numero());
        item.setCodigoFornecedor(limitar(lido.codigo() == null ? String.valueOf(lido.numero()) : lido.codigo(), 60));
        item.setEan(lido.ean());
        item.setDescricao(lido.descricao());
        item.setNcm(lido.ncm());
        item.setCest(lido.cest());
        item.setCfop(lido.cfop());
        item.setUnidadeComercial(limitar(lido.unidade() == null ? "UN" : lido.unidade(), 6));
        item.setQuantidade(lido.quantidade());
        item.setValorUnitario(lido.valorUnitario());
        item.setValorTotal(lido.valorTotal().setScale(2, RoundingMode.HALF_UP));
        item.setUnidadeMedida(unidadeVenda(item.getUnidadeComercial()));
        fatorRepository.findByEmpresaIdAndEmitenteCnpjAndCodigoFornecedorAndUnidadeComercial(empresa.getId(),
                        nota.getEmitenteCnpj(), item.getCodigoFornecedor(), item.getUnidadeComercial())
                .ifPresent(lembrado -> {
                    item.setFatorConversao(lembrado.getFatorConversao());
                    item.setFatorConfirmado(true);
                    item.setFatorLembrado(true);
                });
        for (NfeXmlParser.Lote loteLido : lido.lotes()) {
            NotaFiscalEntradaLote lote = new NotaFiscalEntradaLote();
            lote.setEmpresa(empresa);
            lote.setItem(item);
            lote.setNumeroLote(loteLido.numero());
            lote.setQuantidade(loteLido.quantidade() == null ? null : loteLido.quantidade().setScale(3, RoundingMode.HALF_UP));
            lote.setDataFabricacao(loteLido.fabricacao());
            lote.setDataValidade(loteLido.validade());
            item.getLotes().add(lote);
        }
        item.getLotes().sort(Comparator.comparing(NotaFiscalEntradaLote::getDataValidade,
                Comparator.nullsLast(Comparator.naturalOrder())));
        String codigoInterno = codigoInterno(nota.getEmitenteCnpj(), item.getCodigoFornecedor());
        Optional<Produto> produto = item.getEan() == null ? Optional.empty()
                : barcodeRepository.findByEmpresaIdAndCodigoBarrasAndAtivoTrue(empresa.getId(), item.getEan())
                        .map(ProdutoCodigoBarras::getProduto);
        if (produto.isEmpty()) produto = produtoRepository.findByCodigoInternoAndEmpresaId(codigoInterno, empresa.getId());
        if (produto.isPresent()) {
            item.setAcao(NotaFiscalItemAcao.VINCULAR);
            item.setProduto(produto.get());
        } else {
            item.setAcao(NotaFiscalItemAcao.CRIAR);
            item.setNomeProduto(lido.descricao());
            item.setCategoria(categoriaService.sugerirPorNcm(empresa, lido.ncm()).orElse(null));
        }
        precificar(item);
        avaliar(item);
        return item;
    }

    /** Recalcula o status do item a partir do que já foi decidido na revisão. */
    private void avaliar(NotaFiscalEntradaItem item) {
        if (item.getStatus() == NotaFiscalItemStatus.IMPORTADO) return;
        String pendencia = null;
        if (item.getAcao() == NotaFiscalItemAcao.VINCULAR) {
            if (item.getProduto() == null) pendencia = "Escolha o produto do catálogo";
        } else {
            if (item.getNomeProduto() == null || item.getNomeProduto().isBlank()) pendencia = "Informe o nome do produto";
            else if (item.getPrecoVenda() == null) pendencia = item.isAguardandoFator()
                    ? "Informe quantas unidades vêm em cada " + item.getUnidadeComercial() + " ou o preço de venda"
                    : "Informe o preço de venda";
            else if (item.getCategoria() == null) pendencia = "Escolha a categoria";
        }
        if (pendencia != null) {
            item.setStatus(NotaFiscalItemStatus.PENDENTE);
            item.setMensagem(pendencia);
        } else if (loteVencido(item).isPresent()) {
            NotaFiscalEntradaLote lote = loteVencido(item).get();
            item.setStatus(NotaFiscalItemStatus.AVISO);
            item.setMensagem("Lote " + lote.getNumeroLote() + " vencido em " + DATA.format(lote.getDataValidade()));
        } else if (item.isAguardandoFator()) {
            item.setStatus(NotaFiscalItemStatus.AVISO);
            item.setMensagem("Nota em " + item.getUnidadeComercial() + ": confira quantas unidades vêm em cada embalagem");
        } else {
            item.setStatus(NotaFiscalItemStatus.PRONTO);
            String lembrado = item.isFatorLembrado()
                    ? " · " + item.getFatorConversao().stripTrailingZeros().toPlainString() + " por "
                            + item.getUnidadeComercial() + ", como na última nota"
                    : "";
            item.setMensagem((item.getAcao() == NotaFiscalItemAcao.VINCULAR
                    ? "Soma ao estoque de " + item.getProduto().getNome() + mudancaDePreco(item) : "Produto novo")
                    + lembrado);
        }
    }

    private static Optional<NotaFiscalEntradaLote> loteVencido(NotaFiscalEntradaItem item) {
        LocalDate hoje = LocalDate.now(FUSO);
        return item.getLotes().stream()
                .filter(l -> l.getDataValidade() != null && l.getDataValidade().isBefore(hoje))
                .findFirst();
    }

    private static void usarMargem(NotaFiscalEntradaItem item) {
        item.setPrecoVenda(null);
        item.setPrecoAutomatico(true);
    }

    /**
     * Preço pela margem da categoria sobre o custo de uma unidade. Item novo usa a categoria escolhida;
     * item vinculado usa a do produto e, com a regra "não reduzir" da Empresa, custo menor mantém o preço.
     * Preço digitado na revisão não é recalculado. Em caixa ou fardo sem as unidades por embalagem o
     * custo é o da embalagem inteira: a margem espera o fator (o vinculado mantém o preço atual).
     */
    private void precificar(NotaFiscalEntradaItem item) {
        boolean vincular = item.getAcao() == NotaFiscalItemAcao.VINCULAR;
        item.setPrecoAtual(vincular && item.getProduto() != null ? item.getProduto().getPreco() : null);
        if (!item.isPrecoAutomatico() && item.getPrecoVenda() != null) return;
        CategoriaProduto categoria = vincular
                ? (item.getProduto() == null ? null : item.getProduto().getCategoria())
                : item.getCategoria();
        BigDecimal sugerido = item.isAguardandoFator()
                ? (vincular ? item.getPrecoAtual() : null)
                : CategoriaProdutoService.precoComMargem(item.getCustoUnitarioVenda(),
                        categoria == null ? null : categoria.getMargemPercentual());
        if (sugerido != null && vincular && item.getPrecoAtual() != null && item.getEmpresa().isNaoReduzirPreco()
                && sugerido.compareTo(item.getPrecoAtual()) < 0) {
            sugerido = item.getPrecoAtual();
        }
        item.setPrecoVenda(sugerido == null ? null : MoneyPolicy.persistence(sugerido));
        item.setPrecoAutomatico(sugerido != null);
    }

    private static String mudancaDePreco(NotaFiscalEntradaItem item) {
        if (item.getPrecoVenda() == null || item.getPrecoAtual() == null
                || item.getPrecoVenda().compareTo(item.getPrecoAtual()) == 0) return "";
        return " · preço " + reais(item.getPrecoAtual()) + " → " + reais(item.getPrecoVenda());
    }

    private static String reais(BigDecimal valor) {
        return "R$ " + valor.setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    /** Item vinculado com preço novo (margem ou digitado na revisão) atualiza o preço do produto. */
    private void atualizarPreco(Empresa empresa, Produto produto, NotaFiscalEntradaItem item, NotaFiscalEntrada nota) {
        BigDecimal novo = item.getPrecoVenda();
        if (novo == null || novo.compareTo(produto.getPreco()) == 0) return;
        BigDecimal antes = produto.getPreco();
        Set<String> condominios = Set.copyOf(
                estoqueCondominioRepository.findActiveCondominiumIdsByProductId(produto.getIdProduto()));
        produto.setPreco(novo);
        produto.setUpdateAt(Instant.now());
        produtoRepository.saveAndFlush(produto);
        auditLogService.record(empresa, "PRODUCT_PRICE_UPDATED", "Produto", produto.getIdProduto(),
                Map.of("preco", antes.toPlainString()), Map.of("preco", novo.toPlainString()),
                Map.of("notaFiscalId", nota.getId(), "origem", item.isPrecoAutomatico() ? "MARGEM" : "REVISAO"));
        eventPublisher.publishEvent(new ProdutoCatalogChangedEvent(
                produto.getIdProduto(), ProdutoCatalogChangeReason.PRODUCT_UPDATED, condominios));
    }

    private Optional<Produto> existente(String empresaId, NotaFiscalEntradaItem item) {
        if (item.getEan() != null) {
            var porEan = barcodeRepository.findByEmpresaIdAndCodigoBarrasAndAtivoTrue(empresaId, item.getEan());
            if (porEan.isPresent()) return porEan.map(ProdutoCodigoBarras::getProduto);
        }
        return produtoRepository.findByCodigoInternoAndEmpresaId(
                codigoInterno(item.getNota().getEmitenteCnpj(), item.getCodigoFornecedor()), empresaId);
    }

    private Produto criarProduto(Empresa empresa, NotaFiscalEntrada nota, NotaFiscalEntradaItem item) {
        Produto produto = new Produto();
        produto.setEmpresa(empresa);
        produto.setCodigoInterno(codigoInterno(nota.getEmitenteCnpj(), item.getCodigoFornecedor()));
        produto.setNome(item.getNomeProduto());
        produto.setPreco(item.getPrecoVenda());
        produto.setCategoria(item.getCategoria());
        produto.setUnidadeMedida(item.getUnidadeMedida());
        produto.setStatus(true);
        if (item.getEan() != null) produto.adicionarCodigoBarras(item.getEan(), "EAN", true);
        if (item.getNcm() != null || item.getCest() != null || item.getEan() != null) {
            ProdutoFiscal fiscal = new ProdutoFiscal();
            fiscal.setEmpresa(empresa);
            fiscal.setProduto(produto);
            fiscal.setNcm(item.getNcm());
            fiscal.setCest(item.getCest());
            fiscal.setGtinTributavel(item.getEan());
            fiscal.setUnidadeTributavel(item.getUnidadeComercial());
            produto.setFiscal(fiscal);
        }
        produto = produtoRepository.saveAndFlush(produto);
        auditLogService.record(empresa, "PRODUCT_IMPORTED", "Produto", produto.getIdProduto(), null,
                Map.of("codigoInterno", produto.getCodigoInterno(), "notaFiscalId", nota.getId()), Map.of());
        eventPublisher.publishEvent(new ProdutoCatalogChangedEvent(
                produto.getIdProduto(), ProdutoCatalogChangeReason.PRODUCT_CREATED, Set.of()));
        return produto;
    }

    /** Guarda as unidades por embalagem confirmadas para a próxima nota deste fornecedor. */
    private void lembrarFator(Empresa empresa, NotaFiscalEntrada nota, NotaFiscalEntradaItem item) {
        if (!item.isFatorConfirmado() || (!item.isEmbalagem() && item.getFatorConversao().compareTo(BigDecimal.ONE) == 0)) {
            return;
        }
        FatorConversaoFornecedor memoria = fatorRepository
                .findByEmpresaIdAndEmitenteCnpjAndCodigoFornecedorAndUnidadeComercial(empresa.getId(),
                        nota.getEmitenteCnpj(), item.getCodigoFornecedor(), item.getUnidadeComercial())
                .orElseGet(() -> {
                    FatorConversaoFornecedor novo = new FatorConversaoFornecedor();
                    novo.setEmpresa(empresa);
                    novo.setEmitenteCnpj(nota.getEmitenteCnpj());
                    novo.setCodigoFornecedor(item.getCodigoFornecedor());
                    novo.setUnidadeComercial(item.getUnidadeComercial());
                    return novo;
                });
        memoria.setFatorConversao(item.getFatorConversao());
        fatorRepository.save(memoria);
    }

    private void darEntrada(Empresa empresa, Produto produto, NotaFiscalEntradaItem item,
                            NotaFiscalEntrada nota, User usuario, String motivo) {
        EstoqueEmpresa estoque = estoqueRepository.findForUpdate(empresa.getId(), produto.getIdProduto())
                .orElseGet(() -> {
                    EstoqueEmpresa novo = new EstoqueEmpresa();
                    novo.setEmpresa(empresa);
                    novo.setProduto(produto);
                    novo.setQuantidade(BigDecimal.ZERO.setScale(3));
                    novo.setAtivo(true);
                    return estoqueRepository.saveAndFlush(novo);
                });
        BigDecimal anterior = estoque.getQuantidade();
        BigDecimal delta = item.getQuantidadeEntrada();
        BigDecimal posterior = anterior.add(delta).setScale(3, RoundingMode.UNNECESSARY);
        estoque.setQuantidade(posterior);
        estoqueRepository.save(estoque);
        MovimentacaoEstoque movimento = new MovimentacaoEstoque();
        movimento.setEmpresa(empresa);
        movimento.setEstoqueEmpresa(estoque);
        movimento.setTipo(TipoMovimentacaoEstoque.ENTRADA);
        movimento.setQuantidade(delta);
        movimento.setQuantidadeAnterior(anterior);
        movimento.setQuantidadePosterior(posterior);
        movimento.setCreatedBy(usuario);
        movimento.setMotivo(motivo);
        movimento.setChaveIdempotencia("NFE:" + nota.getId() + ":" + item.getId());
        movimentoRepository.save(movimento);
        auditLogService.record(empresa, "ESTOQUE_EMPRESA_ENTRADA", "EstoqueEmpresa", estoque.getId(), null,
                Map.of("quantidade", delta, "saldo", posterior), Map.of("motivo", motivo, "notaFiscalId", nota.getId()));
    }

    private NotaFiscalEntrada nota(String id) {
        return notaRepository.findByIdAndEmpresaId(id, EmpresaContext.require())
                .orElseThrow(() -> new NoSuchElementException("NF-e não encontrada"));
    }

    /** Código estável por fornecedor: a próxima nota dele casa o item mesmo sem EAN. */
    static String codigoInterno(String cnpjEmitente, String codigoFornecedor) {
        String raiz = cnpjEmitente == null ? "" : digitos(cnpjEmitente);
        raiz = raiz.length() > 8 ? raiz.substring(0, 8) : raiz;
        return limitar("NF" + raiz + "-" + codigoFornecedor.trim(), 80);
    }

    static UnidadeMedida unidadeVenda(String unidadeComercial) {
        return switch (unidadeComercial) {
            case "KG", "KGS" -> UnidadeMedida.KG;
            case "L", "LT", "LTS" -> UnidadeMedida.LITRO;
            default -> UnidadeMedida.UN;
        };
    }

    private static String digitos(String valor) { return valor == null ? "" : valor.replaceAll("\\D", ""); }

    private static String limitar(String valor, int max) {
        return valor.length() <= max ? valor : valor.substring(0, max);
    }

    private String sha256(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (Exception ex) { throw new IllegalStateException("SHA-256 indisponível", ex); }
    }

    private User usuarioAtual(String empresaId) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof User user && user.getEmpresa() != null
                && empresaId.equals(user.getEmpresa().getId())) return user;
        return null;
    }
}
