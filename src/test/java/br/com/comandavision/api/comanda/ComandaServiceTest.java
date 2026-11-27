package br.com.comandavision.api.comanda;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.web.client.ResourceAccessException;
import java.util.Map;
import br.com.comandavision.api.usuario.supabase.SupabaseAdminClient;
import br.com.comandavision.api.usuario.supabase.UsuarioSupabase;
import org.hibernate.exception.ConstraintViolationException;
import java.sql.SQLException;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import br.com.comandavision.api.categoria.Categoria;
import br.com.comandavision.api.categoria.CategoriaInativaException;
import br.com.comandavision.api.comanda.dto.AdicionarItemComandaRequest;
import br.com.comandavision.api.comanda.dto.AtualizarItemComandaRequest;
import br.com.comandavision.api.comanda.dto.CancelarComandaRequest;
import br.com.comandavision.api.comanda.dto.ComandaDetalhadaResponse;
import br.com.comandavision.api.comanda.dto.CriarComandaRequest;
import br.com.comandavision.api.pagamento.SituacaoPagamento;
import br.com.comandavision.api.produto.Produto;
import br.com.comandavision.api.produto.ProdutoRepository;

@ExtendWith(MockitoExtension.class)
public class ComandaServiceTest {
    @Mock
    private ComandaRepository comandaRepository;

    @Mock
    private ItemComandaRepository itemComandaRepository;

    @Mock
    private ProdutoRepository produtoRepository;

    @Mock
    private SupabaseAdminClient supabaseAdminClient;

    @InjectMocks
    private ComandaService comandaService;

    @Test
    void deveResolverNomeNoHistoricoSemAlterarRegistroOriginal() {
        UUID autor = UUID.randomUUID();
        Comanda comanda = new Comanda("Mesa de teste", null);
        comanda.cancelar("Pedido duplicado", autor, null);
        when(comandaRepository.findById(7L)).thenReturn(Optional.of(comanda));
        when(itemComandaRepository.findByComandaIdOrderByCriadoEmAsc(7L)).thenReturn(List.of());
        when(supabaseAdminClient.buscarUsuario(autor))
                .thenReturn(new UsuarioSupabase(autor, null, Map.of("nome", "  Maria Silva  "), null, null, null));

        var resposta = comandaService.buscarPorId(7L);

        assertEquals(autor, resposta.canceladaPor());
        assertEquals("Maria Silva", resposta.canceladaPorNome());
        assertNull(comanda.getCanceladaPorNome());
    }

    @Test
    void deveManterHistoricoDisponivelSeAuthFalhar() {
        UUID autor = UUID.randomUUID();
        Comanda comanda = new Comanda("Mesa de teste", null);
        comanda.cancelar("Pedido duplicado", autor, null);
        when(comandaRepository.findById(7L)).thenReturn(Optional.of(comanda));
        when(itemComandaRepository.findByComandaIdOrderByCriadoEmAsc(7L)).thenReturn(List.of());
        when(supabaseAdminClient.buscarUsuario(autor)).thenThrow(new ResourceAccessException("timeout"));

        var resposta = comandaService.buscarPorId(7L);

        assertEquals(autor, resposta.canceladaPor());
        assertNull(resposta.canceladaPorNome());
    }

    @Test
    void deveMapearComandasAReceberSemRecalcularValores() {
        var projection = org.mockito.Mockito.mock(ComandaAReceberProjection.class);
        OffsetDateTime fechadaEm = OffsetDateTime.parse("2026-11-03T19:42:00-03:00");
        when(projection.getId()).thenReturn(1042L);
        when(projection.getIdentificacao()).thenReturn("Mesa 6");
        when(projection.getFechadaEm()).thenReturn(fechadaEm.toInstant());
        when(projection.getTotal()).thenReturn(new BigDecimal("100.00"));
        when(projection.getTotalPago()).thenReturn(new BigDecimal("60.00"));
        when(projection.getSaldoRestante()).thenReturn(new BigDecimal("40.00"));
        when(projection.getSituacaoPagamento()).thenReturn("PARCIAL");
        when(comandaRepository.listarAReceber()).thenReturn(List.of(projection));

        var resposta = comandaService.listarAReceber();

        assertEquals(1, resposta.size());
        assertEquals(1042L, resposta.getFirst().id());
        assertEquals("Mesa 6", resposta.getFirst().identificacao());
        assertEquals(fechadaEm.toInstant(), resposta.getFirst().fechadaEm().toInstant());
        assertEquals(new BigDecimal("100.00"), resposta.getFirst().total());
        assertEquals(new BigDecimal("60.00"), resposta.getFirst().totalPago());
        assertEquals(new BigDecimal("40.00"), resposta.getFirst().saldoRestante());
        assertEquals(SituacaoPagamento.PARCIAL, resposta.getFirst().situacaoPagamento());
    }

    @Test
    void deveAbrirComandaComIdentificacaoNovaSemEspacosNasExtremidades() {
        when(comandaRepository.saveAndFlush(any(Comanda.class)))
                .thenAnswer(invocacao -> invocacao.getArgument(0));

        var resposta = comandaService.abrir(new CriarComandaRequest("  Mesa 01  ", "Aniversário"));

        assertEquals("Mesa 01", resposta.identificacao());
        assertEquals("Aniversário", resposta.observacao());
        assertEquals(StatusComanda.ABERTA, resposta.status());
        verify(comandaRepository).existeAbertaComIdentificacao("Mesa 01");
    }

    @Test
    void deveRecusarIdentificacaoJaAbertaAntesDeSalvar() {
        when(comandaRepository.existeAbertaComIdentificacao("Mesa 01")).thenReturn(true);

        var erro = assertThrows(ComandaIdentificacaoDuplicadaException.class,
                () -> comandaService.abrir(new CriarComandaRequest("Mesa 01", null)));

        assertEquals("Já existe uma comanda aberta com essa descrição.", erro.getMessage());
        verify(comandaRepository, never()).saveAndFlush(any(Comanda.class));
    }

    @Test
    void deveTraduzirConflitoDoIndiceQuandoOutraPessoaAbreAoMesmoTempo() {
        var causa = new ConstraintViolationException("duplicada", new SQLException("duplicada", "23505"),
                ComandaIdentificacaoDuplicadaException.INDICE_UNICO);
        when(comandaRepository.saveAndFlush(any(Comanda.class)))
                .thenThrow(new DataIntegrityViolationException("duplicada", causa));

        var erro = assertThrows(ComandaIdentificacaoDuplicadaException.class,
                () -> comandaService.abrir(new CriarComandaRequest("Mesa 01", null)));

        assertEquals("Já existe uma comanda aberta com essa descrição.", erro.getMessage());
    }

    @Test
    void naoDeveConfundirOutrasViolacoesDeIntegridadeComIdentificacaoDuplicada() {
        var causa = new ConstraintViolationException("outra regra", new SQLException("outra regra", "23514"),
                "ck_comandas_status");
        var erroEsperado = new DataIntegrityViolationException("outra regra", causa);
        when(comandaRepository.saveAndFlush(any(Comanda.class))).thenThrow(erroEsperado);

        assertEquals(erroEsperado, assertThrows(DataIntegrityViolationException.class,
                () -> comandaService.abrir(new CriarComandaRequest("Mesa 01", null))));
    }

    @Test
    void deveReconhecerRestricaoPelosDadosEstruturadosMesmoComMensagemLocalizada() {
        var erroServidor = new ServerErrorMessage("SERROR\0C23505\0nuk_comandas_abertas_identificacao\0MIdentificação duplicada\0\0");
        var causa = new PSQLException(erroServidor);
        when(comandaRepository.saveAndFlush(any(Comanda.class)))
                .thenThrow(new DataIntegrityViolationException("falha", causa));

        assertThrows(ComandaIdentificacaoDuplicadaException.class,
                () -> comandaService.abrir(new CriarComandaRequest("Mesa 01", null)));
    }

    @Test
    public void naoDeveFecharComandaSemItens() {
        Long comandaId = 10L;
        Comanda comanda = new Comanda("Mesa 10", null);

        when(comandaRepository.findByIdForUpdate(comandaId))
                .thenReturn(Optional.of(comanda));

        when(itemComandaRepository.findByComandaIdOrderByCriadoEmAsc(comandaId))
                .thenReturn(List.of());

        assertThrows(ComandaSemItensException.class, () -> comandaService.fechar(comandaId));
    }

    @Test
    void naoDeveAdicionarItemEmComandaFechada() {
        Long comandaId = 10L;

        Comanda comanda = new Comanda("Mesa 10", null);
        comanda.fechar();

        AdicionarItemComandaRequest request = new AdicionarItemComandaRequest(
                5L,
                2,
                null);

        when(comandaRepository.findByIdForUpdate(comandaId))
                .thenReturn(Optional.of(comanda));

        assertThrows(
                ComandaNaoEstaAbertaException.class,
                () -> comandaService.adicionarItem(
                        comandaId,
                        request));

        verifyNoInteractions(
                produtoRepository,
                itemComandaRepository);
    }

    @Test
    void naoDeveAtualizarItemQueNaoPertenceAComanda() {
        Long comandaId = 10L;
        Long itemId = 50L;

        Comanda comanda = new Comanda("Mesa 10", null);

        AtualizarItemComandaRequest request = new AtualizarItemComandaRequest(
                3,
                "Observação alterada");

        when(comandaRepository.findByIdForUpdate(comandaId))
                .thenReturn(Optional.of(comanda));

        when(itemComandaRepository
                .findByIdAndComandaId(itemId, comandaId))
                .thenReturn(Optional.empty());

        assertThrows(
                ItemComandaNaoEncontradoException.class,
                () -> comandaService.atualizarItem(
                        comandaId,
                        itemId,
                        request));
    }

    @Test
    void deveFecharComandaComItens() {
        Long comandaId = 10L;

        Comanda comanda = new Comanda("Mesa 10", null);

        Categoria categoria = new Categoria("Bebidas", null);

        Produto produto = new Produto(
                categoria,
                "Coca-Cola",
                null,
                new BigDecimal("6.00"));

        ItemComanda item = new ItemComanda(
                comanda,
                produto,
                2,
                null);

        when(comandaRepository.findByIdForUpdate(comandaId))
                .thenReturn(Optional.of(comanda));

        when(itemComandaRepository
                .findByComandaIdOrderByCriadoEmAsc(comandaId))
                .thenReturn(List.of(item));

        ComandaDetalhadaResponse resposta = comandaService.fechar(comandaId);

        assertEquals(
                StatusComanda.FECHADA,
                resposta.status());

        assertNotNull(resposta.fechadaEm());

        assertEquals(
                new BigDecimal("12.00"),
                resposta.total());

        assertEquals(1, resposta.itens().size());
    }

    @Test
    void naoDeveAdicionarItemDeCategoriaInativa() {
        Long comandaId = 10L;
        Comanda comanda = new Comanda("Mesa 10", null);

        Categoria categoria = new Categoria(
                "Sazonais",
                "Produtos de temporada");
        categoria.setAtiva(false);

        Produto produto = new Produto(
                categoria,
                "Quentão",
                "Copo 300 ml",
                new BigDecimal("12.00"));

        AdicionarItemComandaRequest request = new AdicionarItemComandaRequest(
                5L,
                1,
                null);

        when(comandaRepository.findByIdForUpdate(comandaId))
                .thenReturn(Optional.of(comanda));

        when(produtoRepository.findById(5L))
                .thenReturn(Optional.of(produto));

        assertThrows(
                CategoriaInativaException.class,
                () -> comandaService.adicionarItem(comandaId, request));

        verifyNoInteractions(itemComandaRepository);
    }

    // ---- Cancelamento auditável ----

    private static final UUID AUTOR = UUID.fromString("b35bbcb0-1128-45a2-bd16-cb8d99be154f");

    private static ItemComanda item(Comanda comanda, String preco, int quantidade) {
        Produto produto = new Produto(new Categoria("Bebidas", null), "Suco", null, new BigDecimal(preco));
        return new ItemComanda(comanda, produto, quantidade, "sem gelo");
    }

    private static Comanda comandaCancelada() {
        Comanda comanda = new Comanda("Mesa 10", null);
        comanda.cancelar("Cancelada anteriormente", UUID.fromString("35f72406-1291-45cb-a637-8404a687c931"), null);
        return comanda;
    }

    @Test
    void deveCancelarComandaAbertaSemItensRegistrandoAuditoria() {
        Long comandaId = 10L;
        Comanda comanda = new Comanda("Mesa 10", null);
        when(comandaRepository.findByIdForUpdate(comandaId)).thenReturn(Optional.of(comanda));
        when(itemComandaRepository.findByComandaIdOrderByCriadoEmAsc(comandaId)).thenReturn(List.of());

        ComandaDetalhadaResponse resposta = comandaService.cancelar(
                comandaId, new CancelarComandaRequest("  Cliente desistiu  "), AUTOR);

        assertEquals(StatusComanda.CANCELADA, resposta.status());
        assertEquals(AUTOR, resposta.canceladaPor());
        assertNull(resposta.canceladaPorNome());
        assertEquals("Cliente desistiu", resposta.motivoCancelamento());
        assertNotNull(resposta.canceladaEm());
        assertTrue(resposta.itens().isEmpty());
        assertEquals(BigDecimal.ZERO, resposta.total());
        verify(comandaRepository).existePagamentoVinculado(comandaId);
        verify(comandaRepository).existeCobrancaPixVinculada(comandaId);
        verify(comandaRepository, never()).findById(any());
    }

    @Test
    void deveCancelarComandaAbertaComItensPreservandoItensEValores() {
        Long comandaId = 10L;
        Comanda comanda = new Comanda("Mesa 10", null);
        ItemComanda suco = item(comanda, "6.00", 2);
        ItemComanda agua = item(comanda, "3.50", 1);
        when(comandaRepository.findByIdForUpdate(comandaId)).thenReturn(Optional.of(comanda));
        when(itemComandaRepository.findByComandaIdOrderByCriadoEmAsc(comandaId)).thenReturn(List.of(suco, agua));

        ComandaDetalhadaResponse resposta = comandaService.cancelar(
                comandaId, new CancelarComandaRequest("Pedido lançado na mesa errada"), AUTOR);

        assertEquals(StatusComanda.CANCELADA, resposta.status());
        assertEquals(2, resposta.itens().size());
        assertEquals(new BigDecimal("15.50"), resposta.total());
        assertEquals(2, suco.getQuantidade());
        assertEquals(new BigDecimal("6.00"), suco.getPrecoUnitario());
        assertEquals("sem gelo", suco.getObservacao());
        // Nenhum item é removido nem alterado pelo cancelamento.
        verify(itemComandaRepository).findByComandaIdOrderByCriadoEmAsc(comandaId);
        verifyNoMoreInteractions(itemComandaRepository);
    }

    @Test
    void deveGravarComoAutorSomenteOUsuarioAutenticadoRecebido() {
        Long comandaId = 10L;
        UUID outroUsuario = UUID.fromString("35f72406-1291-45cb-a637-8404a687c931");
        Comanda comanda = new Comanda("Mesa 10", null);
        when(comandaRepository.findByIdForUpdate(comandaId)).thenReturn(Optional.of(comanda));
        when(itemComandaRepository.findByComandaIdOrderByCriadoEmAsc(comandaId)).thenReturn(List.of());

        comandaService.cancelar(comandaId, new CancelarComandaRequest("Cliente desistiu"), outroUsuario);

        assertEquals(outroUsuario, comanda.getCanceladaPor());
    }

    @Test
    void naoDeveCancelarSemUsuarioAutenticado() {
        assertThrows(CancelamentoComandaInvalidoException.class,
                () -> comandaService.cancelar(10L, new CancelarComandaRequest("Cliente desistiu"), null));

        verifyNoInteractions(comandaRepository, itemComandaRepository);
    }

    @Test
    void naoDeveCancelarSemCorpo() {
        assertThrows(CancelamentoComandaInvalidoException.class,
                () -> comandaService.cancelar(10L, null, AUTOR));

        verifyNoInteractions(comandaRepository, itemComandaRepository);
    }

    @Test
    void naoDeveCancelarComMotivoInvalidoMesmoSemPassarPelaValidacaoHttp() {
        Long comandaId = 10L;
        for (String motivo : new String[] { null, "", "   ", " ab ", "a".repeat(501) }) {
            Comanda comanda = new Comanda("Mesa 10", null);
            when(comandaRepository.findByIdForUpdate(comandaId)).thenReturn(Optional.of(comanda));
            when(itemComandaRepository.findByComandaIdOrderByCriadoEmAsc(comandaId)).thenReturn(List.of());

            assertThrows(CancelamentoComandaInvalidoException.class,
                    () -> comandaService.cancelar(comandaId, new CancelarComandaRequest(motivo), AUTOR));

            assertEquals(StatusComanda.ABERTA, comanda.getStatus());
            assertNull(comanda.getCanceladaPor());
        }
    }

    @Test
    void naoDeveCancelarComandaInexistente() {
        when(comandaRepository.findByIdForUpdate(99L)).thenReturn(Optional.empty());

        assertThrows(ComandaNaoEncontradaException.class,
                () -> comandaService.cancelar(99L, new CancelarComandaRequest("Cliente desistiu"), AUTOR));
    }

    @Test
    void naoDeveCancelarComandaFechada() {
        Long comandaId = 10L;
        Comanda comanda = new Comanda("Mesa 10", null);
        comanda.fechar();
        when(comandaRepository.findByIdForUpdate(comandaId)).thenReturn(Optional.of(comanda));

        assertThrows(ComandaNaoEstaAbertaException.class,
                () -> comandaService.cancelar(comandaId, new CancelarComandaRequest("Cliente desistiu"), AUTOR));

        assertEquals(StatusComanda.FECHADA, comanda.getStatus());
        assertNull(comanda.getCanceladaPor());
        verify(comandaRepository, never()).existePagamentoVinculado(any());
        verifyNoInteractions(itemComandaRepository);
    }

    @Test
    void naoDeveCancelarNovamenteComandaCancelada() {
        Long comandaId = 10L;
        Comanda comanda = comandaCancelada();
        when(comandaRepository.findByIdForUpdate(comandaId)).thenReturn(Optional.of(comanda));

        assertThrows(ComandaNaoEstaAbertaException.class,
                () -> comandaService.cancelar(comandaId, new CancelarComandaRequest("Outro motivo"), AUTOR));

        assertEquals("Cancelada anteriormente", comanda.getMotivoCancelamento());
        verifyNoInteractions(itemComandaRepository);
    }

    @Test
    void naoDeveCancelarComandaComQualquerPagamentoVinculado() {
        Long comandaId = 10L;
        Comanda comanda = new Comanda("Mesa 10", null);
        when(comandaRepository.findByIdForUpdate(comandaId)).thenReturn(Optional.of(comanda));
        when(comandaRepository.existePagamentoVinculado(comandaId)).thenReturn(true);

        assertThrows(ComandaComMovimentacaoFinanceiraException.class,
                () -> comandaService.cancelar(comandaId, new CancelarComandaRequest("Cliente desistiu"), AUTOR));

        assertEquals(StatusComanda.ABERTA, comanda.getStatus());
        assertNull(comanda.getCanceladaEm());
        verifyNoInteractions(itemComandaRepository);
    }

    @Test
    void naoDeveCancelarComandaComCobrancaPixVinculada() {
        Long comandaId = 10L;
        Comanda comanda = new Comanda("Mesa 10", null);
        when(comandaRepository.findByIdForUpdate(comandaId)).thenReturn(Optional.of(comanda));
        when(comandaRepository.existePagamentoVinculado(comandaId)).thenReturn(false);
        when(comandaRepository.existeCobrancaPixVinculada(comandaId)).thenReturn(true);

        assertThrows(ComandaComMovimentacaoFinanceiraException.class,
                () -> comandaService.cancelar(comandaId, new CancelarComandaRequest("Cliente desistiu"), AUTOR));

        assertEquals(StatusComanda.ABERTA, comanda.getStatus());
        verifyNoInteractions(itemComandaRepository);
    }

    @Test
    void comandaCanceladaRecusaTodasAsMutacoesComuns() {
        Long comandaId = 10L;
        when(comandaRepository.findByIdForUpdate(comandaId)).thenReturn(Optional.of(comandaCancelada()));

        assertThrows(ComandaNaoEstaAbertaException.class,
                () -> comandaService.adicionarItem(comandaId, new AdicionarItemComandaRequest(5L, 1, null)));
        assertThrows(ComandaNaoEstaAbertaException.class,
                () -> comandaService.atualizarItem(comandaId, 50L, new AtualizarItemComandaRequest(2, null)));
        assertThrows(ComandaNaoEstaAbertaException.class,
                () -> comandaService.removerItem(comandaId, 50L));
        assertThrows(ComandaNaoEstaAbertaException.class,
                () -> comandaService.fechar(comandaId));

        verifyNoInteractions(itemComandaRepository, produtoRepository);
    }

    @Test
    void todasAsMutacoesTravamAComandaAntesDeAlterar() {
        Long comandaId = 10L;
        Long itemId = 50L;
        Comanda comanda = new Comanda("Mesa 10", null);
        Produto produto = new Produto(new Categoria("Bebidas", null), "Suco", null, new BigDecimal("6.00"));
        ItemComanda existente = new ItemComanda(comanda, produto, 1, null);
        when(comandaRepository.findByIdForUpdate(comandaId)).thenReturn(Optional.of(comanda));
        when(produtoRepository.findById(5L)).thenReturn(Optional.of(produto));
        when(itemComandaRepository.save(any(ItemComanda.class))).thenAnswer(chamada -> chamada.getArgument(0));
        when(itemComandaRepository.findByIdAndComandaId(itemId, comandaId)).thenReturn(Optional.of(existente));
        when(itemComandaRepository.findByComandaIdOrderByCriadoEmAsc(comandaId)).thenReturn(List.of(existente));

        comandaService.adicionarItem(comandaId, new AdicionarItemComandaRequest(5L, 1, null));
        comandaService.atualizarItem(comandaId, itemId, new AtualizarItemComandaRequest(3, null));
        comandaService.removerItem(comandaId, itemId);
        comandaService.fechar(comandaId);

        Comanda outra = new Comanda("Mesa 11", null);
        when(comandaRepository.findByIdForUpdate(11L)).thenReturn(Optional.of(outra));
        when(itemComandaRepository.findByComandaIdOrderByCriadoEmAsc(11L)).thenReturn(List.of());
        comandaService.cancelar(11L, new CancelarComandaRequest("Cliente desistiu"), AUTOR);

        verify(comandaRepository, times(4)).findByIdForUpdate(comandaId);
        verify(comandaRepository).findByIdForUpdate(11L);
        verify(comandaRepository, never()).findById(any());
    }
}
