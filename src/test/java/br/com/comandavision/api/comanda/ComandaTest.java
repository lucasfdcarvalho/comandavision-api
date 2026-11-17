package br.com.comandavision.api.comanda;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.UUID;

import org.junit.jupiter.api.Test;

public class ComandaTest {
    @Test
    public void deveCriarComandaComStatusAberta() {
        Comanda comanda = new Comanda("Mesa 5", "Cliente próximo à janela");

        assertEquals(StatusComanda.ABERTA, comanda.getStatus());
        assertNull(comanda.getFechadaEm());
    }

    @Test
    public void deveFecharComandaAberta() {
        Comanda comanda = new Comanda("Mesa 5", null);

        comanda.fechar();

        assertEquals(StatusComanda.FECHADA, comanda.getStatus());
        assertNotNull(comanda.getFechadaEm());
    }

    @Test
    public void deveCancelarComandaAbertaComAuditoria() {
        Comanda comanda = new Comanda("Mesa 5", null);
        UUID autor = UUID.fromString("b35bbcb0-1128-45a2-bd16-cb8d99be154f");

        comanda.cancelar("  Cliente desistiu  ", autor, null);

        assertEquals(StatusComanda.CANCELADA, comanda.getStatus());
        assertNotNull(comanda.getFechadaEm());
        assertNotNull(comanda.getCanceladaEm());
        assertEquals(comanda.getFechadaEm(), comanda.getCanceladaEm());
        assertEquals(autor, comanda.getCanceladaPor());
        assertNull(comanda.getCanceladaPorNome());
        assertEquals("Cliente desistiu", comanda.getMotivoCancelamento());
    }

    @Test
    public void deveRegistrarNomeDoAutorQuandoInformadoPeloServidor() {
        Comanda comanda = new Comanda("Mesa 5", null);

        comanda.cancelar("Mesa duplicada", UUID.randomUUID(), "  Maria  ");

        assertEquals("Maria", comanda.getCanceladaPorNome());
    }

    @Test
    public void naoDeveCancelarSemAutor() {
        Comanda comanda = new Comanda("Mesa 5", null);

        assertThrows(CancelamentoComandaInvalidoException.class,
                () -> comanda.cancelar("Cliente desistiu", null, null));
        assertEquals(StatusComanda.ABERTA, comanda.getStatus());
        assertNull(comanda.getCanceladaEm());
    }

    @Test
    public void naoDeveCancelarComMotivoInvalido() {
        Comanda comanda = new Comanda("Mesa 5", null);
        UUID autor = UUID.randomUUID();

        for (String motivo : new String[] { null, "", "   ", " ab ", "a".repeat(501) }) {
            assertThrows(CancelamentoComandaInvalidoException.class,
                    () -> comanda.cancelar(motivo, autor, null));
        }
        assertEquals(StatusComanda.ABERTA, comanda.getStatus());
        assertNull(comanda.getMotivoCancelamento());
    }

    @Test
    public void deveAceitarMotivoNosLimites() {
        Comanda curta = new Comanda("Mesa 5", null);
        curta.cancelar(" abc ", UUID.randomUUID(), null);
        assertEquals("abc", curta.getMotivoCancelamento());

        Comanda longa = new Comanda("Mesa 6", null);
        longa.cancelar("a".repeat(500), UUID.randomUUID(), null);
        assertEquals(500, longa.getMotivoCancelamento().length());
    }

    @Test
    public void naoDeveCancelarComandaFechadaNemCancelada() {
        Comanda fechada = new Comanda("Mesa 5", null);
        fechada.fechar();
        assertThrows(IllegalStateException.class,
                () -> fechada.cancelar("Cliente desistiu", UUID.randomUUID(), null));
        assertEquals(StatusComanda.FECHADA, fechada.getStatus());

        Comanda cancelada = new Comanda("Mesa 6", null);
        UUID autorOriginal = UUID.randomUUID();
        cancelada.cancelar("Primeiro motivo", autorOriginal, null);
        assertThrows(IllegalStateException.class,
                () -> cancelada.cancelar("Outro motivo", UUID.randomUUID(), null));
        assertThrows(IllegalStateException.class, cancelada::fechar);
        assertEquals("Primeiro motivo", cancelada.getMotivoCancelamento());
        assertEquals(autorOriginal, cancelada.getCanceladaPor());
    }

    @Test
    public void naoDeveFecharComandaJaFechada() {
        Comanda comanda = new Comanda("Mesa 5", null);
        comanda.fechar();

        assertThrows(IllegalStateException.class, () -> comanda.fechar());
    }
    @Test
    void motivoComApenasEspacosUnicodeNaoPodeSerUsado() {
        for (String motivo : new String[]{"\u00a0\u00a0\u00a0", "\ufeff\ufeff\ufeff", "\u3000\u3000\u3000", " \u00a0 \ufeff "}) {
            Comanda comanda = new Comanda("Fixture", null);
            assertThrows(CancelamentoComandaInvalidoException.class,
                    () -> comanda.cancelar(motivo, java.util.UUID.randomUUID(), null));
            assertEquals(StatusComanda.ABERTA, comanda.getStatus());
        }
        assertEquals("abc", Comanda.normalizarMotivo("\u00a0\ufeff abc \u3000"));
    }
}
