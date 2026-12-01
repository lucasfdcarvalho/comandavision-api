package br.com.comandavision.api.security;

import java.io.IOException;
import java.time.Duration;

import org.springframework.boot.security.oauth2.server.resource.autoconfigure.JwkSetUriJwtDecoderBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.HttpRequest;
import org.springframework.web.client.RestTemplate;

@Configuration(proxyBeanMethods = false)
class JwksClientConfig {

    @Bean
    JwkSetUriJwtDecoderBuilderCustomizer clienteJwksComRetentativa() {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(5));
        var client = new RestTemplate(factory);
        client.getInterceptors().add(JwksClientConfig::repetirConsultaAposFalhaDeIo);
        // Preserve the decoder's default key cache and all JWT validators.
        return builder -> builder.restOperations(client);
    }

    static ClientHttpResponse repetirConsultaAposFalhaDeIo(
            HttpRequest request, byte[] body, ClientHttpRequestExecution execution) throws IOException {
        try {
            return execution.execute(request, body);
        } catch (IOException ex) {
            if (request.getMethod() != HttpMethod.GET
                    || !request.getURI().getPath().endsWith("/.well-known/jwks.json")) {
                throw ex;
            }
            // This client is dedicated to fetching public keys, not to retrying payments.
            return execution.execute(request, body);
        }
    }
}
