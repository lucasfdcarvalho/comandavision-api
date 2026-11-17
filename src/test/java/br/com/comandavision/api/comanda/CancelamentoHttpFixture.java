package br.com.comandavision.api.comanda;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import br.com.comandavision.api.security.*;
import br.com.comandavision.api.exception.GlobalExceptionHandler;
import br.com.comandavision.api.pagamento.*;

/** Test-only local HTTP server: no component scan, external clients, or production configuration. */
public final class CancelamentoHttpFixture {
    // Public disposable test fixture, NEVER a production credential.
    static final String TEST_KEY = "comandavision-local-fixture-only-20261117-not-for-production";
    static SpringApplication application(int port) {
        var app = new SpringApplication(Config.class);
        app.setDefaultProperties(Map.of(
                "spring.config.location", "optional:classpath:/cancel-fixture-only.properties",
                "server.address", "127.0.0.1", "server.port", Integer.toString(port),
                "spring.flyway.enabled", "false",
                "spring.jpa.open-in-view", "false",
                "spring.main.banner-mode", "off"));
        // Do not let external Spring config, arguments or env expose this fixture.
        var environment = new org.springframework.core.env.StandardEnvironment();
        environment.getPropertySources().remove("systemProperties");
        environment.getPropertySources().remove("systemEnvironment");
        app.setEnvironment(environment);
        app.setAddCommandLineProperties(false);
        return app;
    }
    public static void main(String[] args) { application(18089).run(); }

    @TestConfiguration
    @EnableAutoConfiguration
    @EnableJpaRepositories(basePackages = {"br.com.comandavision.api.pagamento", "br.com.comandavision.api.pix"})
    @Import({ComandaCancelamentoPostgresTest.Configuracao.class,
            ComandaController.class, PagamentoController.class, PagamentoService.class,
            SecurityConfig.class, AutenticacaoNaoRealizadaHandler.class,
            AcessoNegadoHandler.class, GlobalExceptionHandler.class})
    static class Config {
        @Bean JwtDecoder jwtDecoder() {
            return NimbusJwtDecoder.withSecretKey(new SecretKeySpec(
                    TEST_KEY.getBytes(StandardCharsets.UTF_8), "HmacSHA256"))
                    .macAlgorithm(MacAlgorithm.HS256).build();
        }
    }
}