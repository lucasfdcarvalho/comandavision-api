package br.com.comandavision.api;

import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/** Test-classpath only. Never package this class in the application artifact. */
public final class TestEnvironmentIsolation implements EnvironmentPostProcessor, Ordered {
    @Override public int getOrder() { return Ordered.LOWEST_PRECEDENCE; }
    @Override public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        // Run after config loading, then override every external autoconfiguration input.
        // Explicit PostgreSQL fixtures use their separately guarded loopback DataSource.
        environment.getPropertySources().addFirst(new MapPropertySource("test-isolation-fail-closed", Map.ofEntries(
            Map.entry("spring.datasource.url", "jdbc:postgresql://127.0.0.1:1/disabled_test_datasource"),
            Map.entry("spring.datasource.username", "disabled_test_user"),
            Map.entry("spring.datasource.password", ""),
            Map.entry("spring.flyway.enabled", "false"),
            Map.entry("spring.flyway.url", "jdbc:postgresql://127.0.0.1:1/disabled_test_datasource"),
            Map.entry("spring.flyway.user", "disabled_test_user"),
            Map.entry("spring.flyway.password", ""),
            Map.entry("spring.jpa.hibernate.ddl-auto", "none"),
            Map.entry("spring.sql.init.mode", "never"),
            Map.entry("spring.security.oauth2.resourceserver.jwt.issuer-uri", "http://127.0.0.1:1/test-only"),
            Map.entry("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", "http://127.0.0.1:1/test-only/jwks"),
            Map.entry("supabase.project-url", "http://127.0.0.1:1"),
            Map.entry("supabase.service-role-key", ""),
            Map.entry("mercadopago.url-base", "http://127.0.0.1:1"),
            Map.entry("mercadopago.modo-teste", "false"),
            Map.entry("mercadopago.access-token", ""),
            Map.entry("mercadopago.webhook-secret", "segredo-de-teste"),
            Map.entry("mercadopago.email-pagador", ""),
            Map.entry("server.address", "127.0.0.1")
        )));
    }
}
