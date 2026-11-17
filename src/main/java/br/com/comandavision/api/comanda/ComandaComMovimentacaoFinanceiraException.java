package br.com.comandavision.api.comanda;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

// O cancelamento de comanda não desfaz movimentação financeira. Qualquer pagamento ou
// cobrança Pix vinculada, em qualquer status, bloqueia o cancelamento.
@ResponseStatus(HttpStatus.CONFLICT)
public class ComandaComMovimentacaoFinanceiraException extends RuntimeException {
    public ComandaComMovimentacaoFinanceiraException(Long id) {
        super("A comanda de ID " + id + " possui pagamento ou cobrança Pix registrada e não pode ser cancelada");
    }
}
