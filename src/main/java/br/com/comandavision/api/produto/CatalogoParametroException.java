package br.com.comandavision.api.produto;
@org.springframework.web.bind.annotation.ResponseStatus(code = org.springframework.http.HttpStatus.BAD_REQUEST)
public class CatalogoParametroException extends RuntimeException {
    public CatalogoParametroException(String mensagem) { super(mensagem); }
}