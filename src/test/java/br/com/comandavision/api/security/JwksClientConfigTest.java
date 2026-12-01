package br.com.comandavision.api.security;

import java.net.SocketTimeoutException;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class JwksClientConfigTest {
    private static final String JWKS = "https://auth.example.test/auth/v1/.well-known/jwks.json";
    private final RestTemplate rest = new RestTemplate();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(rest).build();

    JwksClientConfigTest() {
        rest.getInterceptors().add(JwksClientConfig::repetirConsultaAposFalhaDeIo);
    }

    @Test
    void recuperaQuandoASegundaConsultaResponde() {
        expectTimeout();
        server.expect(requestTo(JWKS)).andExpect(method(HttpMethod.GET)).andRespond(withSuccess("keys", null));
        assertEquals("keys", rest.getForObject(JWKS, String.class));
        server.verify();
    }

    @Test
    void naoInsisteAposDoisTimeouts() {
        expectTimeout();
        expectTimeout();
        assertThrows(ResourceAccessException.class, () -> rest.getForObject(JWKS, String.class));
        server.verify();
    }

    @Test
    void naoRepetePostNemOutrosCaminhos() {
        server.expect(requestTo(JWKS)).andExpect(method(HttpMethod.POST))
                .andRespond(withException(new SocketTimeoutException("teste")));
        String outro = "https://auth.example.test/health";
        server.expect(requestTo(outro)).andExpect(method(HttpMethod.GET))
                .andRespond(withException(new SocketTimeoutException("teste")));
        assertThrows(ResourceAccessException.class, () -> rest.postForObject(JWKS, "", String.class));
        assertThrows(ResourceAccessException.class, () -> rest.getForObject(outro, String.class));
        server.verify();
    }

    private void expectTimeout() {
        server.expect(requestTo(JWKS)).andExpect(method(HttpMethod.GET))
                .andRespond(withException(new SocketTimeoutException("teste")));
    }
}
