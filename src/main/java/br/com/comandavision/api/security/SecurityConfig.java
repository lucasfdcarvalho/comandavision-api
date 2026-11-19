package br.com.comandavision.api.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {
        @Bean
        public SecurityFilterChain securityFilterChain(
                        HttpSecurity http,
                        JwtAuthenticationConverter jwtAuthenticationConverter,
                        AutenticacaoNaoRealizadaHandler autenticacaoHandler,
                        AcessoNegadoHandler acessoNegadoHandler)
                        throws Exception {

                http.csrf(csrf -> csrf.disable())
                                .sessionManagement(session -> session
                                                .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                                .authorizeHttpRequests(authorize -> authorize
                                                .requestMatchers("/swagger-ui.html",
                                                                "/swagger-ui/**",
                                                                "/v3/api-docs/**")
                                                .permitAll()
                                                .requestMatchers(HttpMethod.GET, "/health")
                                                .permitAll()
                                                // Avisos do Mercado Pago: sem login, validados pela assinatura x-signature.
                                                .requestMatchers(HttpMethod.POST, "/webhooks/mercadopago")
                                                .permitAll()
                                                .requestMatchers(HttpMethod.PATCH, "/api/comandas/*/cancelar").hasRole("DONO")
                                                .requestMatchers(HttpMethod.DELETE, "/api/produtos/*", "/api/categorias/*").hasRole("DONO")
                                                .requestMatchers("/api/dashboard/**", "/api/usuarios/**")
                                                .hasRole("DONO")
                                                .requestMatchers(HttpMethod.PATCH,
                                                                "/api/comandas/*/pagamentos/*/corrigir",
                                                                "/api/comandas/*/pagamentos/*/estornar")
                                                .hasAnyRole("DONO", "FUNCIONARIO")
                                                .requestMatchers("/api/**")
                                                .hasAnyRole("DONO", "FUNCIONARIO")
                                                .requestMatchers("/error")
                                                .permitAll()
                                                .anyRequest()
                                                .denyAll())
                                .oauth2ResourceServer(oauth2 -> oauth2
                                                .authenticationEntryPoint(autenticacaoHandler)
                                                .accessDeniedHandler(acessoNegadoHandler)
                                                .jwt(jwt -> jwt.jwtAuthenticationConverter(
                                                                jwtAuthenticationConverter)));

                return http.build();
        }

        @Bean
        public JwtAuthenticationConverter jwtAuthenticationConverter() {

                JwtGrantedAuthoritiesConverter conversorDePapeis = new JwtGrantedAuthoritiesConverter();

                conversorDePapeis.setAuthoritiesClaimName("user_role");
                conversorDePapeis.setAuthorityPrefix("ROLE_");

                JwtAuthenticationConverter conversorJwt = new JwtAuthenticationConverter();

                conversorJwt.setJwtGrantedAuthoritiesConverter(conversorDePapeis);

                return conversorJwt;
        }
}
