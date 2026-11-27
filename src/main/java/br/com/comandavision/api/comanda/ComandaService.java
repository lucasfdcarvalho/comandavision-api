package br.com.comandavision.api.comanda;

import org.springframework.data.domain.Sort;
import org.springframework.dao.DataIntegrityViolationException;
import org.hibernate.exception.ConstraintViolationException;
import org.postgresql.util.PSQLException;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import java.util.List;
import java.util.UUID;

import br.com.comandavision.api.comanda.dto.AdicionarItemComandaRequest;
import br.com.comandavision.api.comanda.dto.CancelarComandaRequest;
import br.com.comandavision.api.comanda.dto.ComandaResponse;
import br.com.comandavision.api.comanda.dto.ComandaAReceberResponse;
import br.com.comandavision.api.comanda.dto.CriarComandaRequest;
import br.com.comandavision.api.comanda.dto.ItemComandaResponse;
import br.com.comandavision.api.comanda.dto.ComandaDetalhadaResponse;
import br.com.comandavision.api.comanda.dto.AtualizarItemComandaRequest;
import br.com.comandavision.api.produto.Produto;
import br.com.comandavision.api.categoria.CategoriaInativaException;
import br.com.comandavision.api.produto.ProdutoInativoException;
import br.com.comandavision.api.produto.ProdutoNaoEncontradoException;
import br.com.comandavision.api.produto.ProdutoRepository;

import br.com.comandavision.api.usuario.GestaoUsuariosIndisponivelException;
import br.com.comandavision.api.usuario.supabase.SupabaseAdminClient;

import org.springframework.transaction.annotation.Transactional;

@Service
public class ComandaService {
    private final ComandaRepository comandaRepository;
    private final ItemComandaRepository itemComandaRepository;
    private final ProdutoRepository produtoRepository;
    private final SupabaseAdminClient supabaseAdminClient;

    public ComandaService(ComandaRepository comandaRepository, ItemComandaRepository itemComandaRepository,
            ProdutoRepository produtoRepository, SupabaseAdminClient supabaseAdminClient) {
        this.comandaRepository = comandaRepository;
        this.itemComandaRepository = itemComandaRepository;
        this.produtoRepository = produtoRepository;
        this.supabaseAdminClient = supabaseAdminClient;
    }

    @Transactional
    public ComandaResponse abrir(CriarComandaRequest request) {
        String identificacao = request.identificacao().trim();
        if (comandaRepository.existeAbertaComIdentificacao(identificacao)) {
            throw new ComandaIdentificacaoDuplicadaException();
        }

        Comanda comanda = new Comanda(identificacao, request.observacao());

        try {
            // O índice arbitra a concorrência. Flush aqui permite traduzir a violação
            // antes do retorno; não se consulta novamente uma transação já abortada.
            return ComandaResponse.from(comandaRepository.saveAndFlush(comanda));
        } catch (DataIntegrityViolationException exception) {
            for (Throwable causa = exception; causa != null; causa = causa.getCause()) {
                // O nome estruturado não depende do idioma das mensagens do banco.
                // Hibernate pode não extraí-lo quando lc_messages não é inglês.
                if (causa instanceof PSQLException postgres
                        && "23505".equals(postgres.getSQLState())
                        && postgres.getServerErrorMessage() != null
                        && ComandaIdentificacaoDuplicadaException.INDICE_UNICO
                                .equals(postgres.getServerErrorMessage().getConstraint())) {
                    throw new ComandaIdentificacaoDuplicadaException(exception);
                }
                if (causa instanceof ConstraintViolationException violacao
                        && ComandaIdentificacaoDuplicadaException.INDICE_UNICO.equals(violacao.getConstraintName())) {
                    throw new ComandaIdentificacaoDuplicadaException(exception);
                }
            }
            throw exception;
        }
    }

    @Transactional(readOnly = true)
    public List<ComandaResponse> listar() {
        return this.comandaRepository.findAll(Sort.by(Sort.Direction.DESC, "abertaEm")).stream()
                .map(ComandaResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public List<ComandaAReceberResponse> listarAReceber() {
        return comandaRepository.listarAReceber().stream()
                .map(ComandaAReceberResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public ComandaDetalhadaResponse buscarPorId(Long id) {
        Comanda comanda = comandaRepository.findById(id)
                .orElseThrow(() -> new ComandaNaoEncontradaException(id));

        List<ItemComanda> itens = itemComandaRepository.findByComandaIdOrderByCriadoEmAsc(id);

        String nome = comanda.getCanceladaPorNome();
        if ((nome == null || nome.isBlank()) && comanda.getCanceladaPor() != null) {
            nome = buscarNomeDoResponsavel(comanda.getCanceladaPor());
        }
        return ComandaDetalhadaResponse.from(comanda, itens, nome);
    }

    // Toda mutação trava a comanda antes de verificar o status: duas operações
    // simultâneas (ex.: cancelar e adicionar item) são serializadas, e a segunda
    // enxerga o status já gravado pela primeira.
    private Comanda travarAberta(Long id) {
        Comanda comanda = comandaRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ComandaNaoEncontradaException(id));

        if (!comanda.estaAberta()) {
            throw new ComandaNaoEstaAbertaException(
                    comanda.getId(),
                    comanda.getStatus());
        }

        return comanda;
    }

    @Transactional
    public ItemComandaResponse adicionarItem(
            Long comandaId,
            AdicionarItemComandaRequest request) {

        Comanda comanda = travarAberta(comandaId);

        Produto produto = produtoRepository.findById(request.produtoId())
                .orElseThrow(() -> new ProdutoNaoEncontradoException(request.produtoId()));

        if (!produto.isAtivo()) {
            throw new ProdutoInativoException(produto.getId());
        }

        if (!produto.getCategoria().isAtiva()) {
            throw new CategoriaInativaException(produto.getCategoria().getId());
        }

        ItemComanda item = new ItemComanda(
                comanda,
                produto,
                request.quantidade(),
                request.observacao());

        ItemComanda itemSalvo = itemComandaRepository.save(item);

        return ItemComandaResponse.from(itemSalvo);
    }

    @Transactional
    public ItemComandaResponse atualizarItem(
            Long comandaId,
            Long itemId,
            AtualizarItemComandaRequest request) {

        travarAberta(comandaId);

        ItemComanda item = itemComandaRepository
                .findByIdAndComandaId(itemId, comandaId)
                .orElseThrow(() -> new ItemComandaNaoEncontradoException(
                        itemId,
                        comandaId));

        item.setQuantidade(request.quantidade());
        item.setObservacao(request.observacao());

        return ItemComandaResponse.from(item);
    }

    @Transactional
    public void removerItem(Long comandaId, Long itemId) {
        travarAberta(comandaId);

        ItemComanda item = itemComandaRepository
                .findByIdAndComandaId(itemId, comandaId)
                .orElseThrow(() -> new ItemComandaNaoEncontradoException(
                        itemId,
                        comandaId));

        itemComandaRepository.delete(item);
    }

    @Transactional
    public ComandaDetalhadaResponse fechar(Long id) {
        Comanda comanda = travarAberta(id);

        List<ItemComanda> itens = itemComandaRepository.findByComandaIdOrderByCriadoEmAsc(id);

        if (itens.isEmpty()) {
            throw new ComandaSemItensException(id);
        }

        comanda.fechar();

        return ComandaDetalhadaResponse.from(comanda, itens);
    }

    // DONO e FUNCIONARIO podem cancelar uma comanda ABERTA, com ou sem itens. Os itens e
    // seus valores são preservados. O autor vem sempre do JWT (nunca do corpo).
    //
    // Pagamentos e cobranças Pix só são criados com a comanda travada (findByIdForUpdate),
    // então, com a trava obtida aqui, o conjunto verificado abaixo não cresce até o commit.
    // O webhook do Pix só altera pagamentos que já existem; como qualquer pagamento
    // bloqueia o cancelamento, um Pix aprovado tarde nunca cai em comanda cancelada por aqui.
    @Transactional
    public ComandaDetalhadaResponse cancelar(Long id, CancelarComandaRequest request, UUID autorId) {
        if (autorId == null) {
            throw new CancelamentoComandaInvalidoException("O usuário responsável pelo cancelamento é obrigatório");
        }
        if (request == null) {
            throw new CancelamentoComandaInvalidoException("O motivo do cancelamento é obrigatório");
        }

        String nome = buscarNomeDoResponsavel(autorId);
        Comanda comanda = travarAberta(id);

        if (comandaRepository.existePagamentoVinculado(id)
                || comandaRepository.existeCobrancaPixVinculada(id)) {
            throw new ComandaComMovimentacaoFinanceiraException(id);
        }

        List<ItemComanda> itens = itemComandaRepository.findByComandaIdOrderByCriadoEmAsc(id);

        comanda.cancelar(request.motivo(), autorId, nome);

        return ComandaDetalhadaResponse.from(comanda, itens);
    }
    private String buscarNomeDoResponsavel(UUID autorId) {
        try {
            var perfil = supabaseAdminClient.buscarUsuario(autorId);
            if (perfil == null || !autorId.equals(perfil.id())) return null;
            String nome = perfil.nome();
            return nome == null ? null : nome.strip();
        } catch (GestaoUsuariosIndisponivelException | RestClientException exception) {
            // Nome indisponivel nao pode bloquear o cancelamento nem a consulta ao historico.
            return null;
        }
    }
}
