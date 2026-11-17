package br.com.comandavision.api.comanda;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.BAD_REQUEST)
public class CancelamentoComandaInvalidoException extends RuntimeException {
    public CancelamentoComandaInvalidoException(String mensagem) {
        super(mensagem);
    }
}
