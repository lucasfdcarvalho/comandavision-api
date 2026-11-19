package br.com.comandavision.api.produto;
@org.springframework.web.bind.annotation.ResponseStatus(code = org.springframework.http.HttpStatus.CONFLICT)
public class CatalogoConflitoException extends RuntimeException {
    public CatalogoConflitoException(String mensagem) { super(mensagem); }
}