package br.com.comandavision.api;

import static org.assertj.core.api.Assertions.assertThat;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.support.SpringFactoriesLoader;
import org.springframework.boot.EnvironmentPostProcessor;

class TestEnvironmentIsolationTest {
    @Test void overridesUnsafeConfigurationWithoutStartingApplicationOrConnecting() {
        var environment = new StandardEnvironment();
        environment.getPropertySources().remove("systemEnvironment");
        environment.getPropertySources().remove("systemProperties");
        environment.getPropertySources().addFirst(new MapPropertySource("simulated-unsafe-input", Map.of(
            "spring.datasource.url", "jdbc:postgresql://production.invalid:5432/postgres",
            "spring.datasource.password", "not-a-real-secret",
            "spring.flyway.enabled", "true",
            "supabase.project-url", "https://production.invalid",
            "mercadopago.access-token", "not-a-real-secret")));
        new TestEnvironmentIsolation().postProcessEnvironment(environment, new SpringApplication(Object.class));
        assertThat(environment.getProperty("spring.datasource.url")).isEqualTo("jdbc:postgresql://127.0.0.1:1/disabled_test_datasource");
        assertThat(environment.getProperty("spring.datasource.password")).isEmpty();
        assertThat(environment.getProperty("spring.flyway.enabled")).isEqualTo("false");
        assertThat(environment.getProperty("supabase.project-url")).isEqualTo("http://127.0.0.1:1");
        assertThat(environment.getProperty("mercadopago.access-token")).isEmpty();
    }
    @Test void guardIsRegisteredOnTestClasspath() {
        assertThat(SpringFactoriesLoader.loadFactoryNames(EnvironmentPostProcessor.class, getClass().getClassLoader()))
            .contains(TestEnvironmentIsolation.class.getName());
    }
}
