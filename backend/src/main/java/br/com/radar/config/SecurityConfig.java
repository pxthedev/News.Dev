package br.com.radar.config;

import br.com.radar.auth.IdentityRepository;
import br.com.radar.common.Errors;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.*;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.*;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {
  @Bean
  PasswordEncoder passwords(@Value("${radar.security.bcrypt-strength:10}") int strength) {
    // Custo 10 (padrão do Spring, mínimo da OWASP): o 12 levava ~5 s por login na CPU da Discloud.
    return new BCryptPasswordEncoder(strength);
  }

  @Bean
  SecretKeySpec jwtKey(@Value("${radar.security.secret}") String secret) {
    if (secret.getBytes(StandardCharsets.UTF_8).length < 32)
      throw new IllegalStateException("JWT_SECRET precisa ter pelo menos 32 bytes");
    return new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
  }

  @Bean
  JwtEncoder encoder(SecretKeySpec key) {
    return new NimbusJwtEncoder(new ImmutableSecret<>(key));
  }

  @Bean
  JwtDecoder decoder(
      SecretKeySpec key,
      IdentityRepository identities,
      @Value("${radar.security.issuer}") String issuer) {
    var decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
    OAuth2TokenValidator<Jwt> session =
        jwt -> {
          String sid = jwt.getClaimAsString("sid");
          if (sid == null || jwt.getSubject() == null || jwt.getExpiresAt() == null)
            return invalid();
          return identities.active(sid, jwt.getSubject())
              ? OAuth2TokenValidatorResult.success()
              : invalid();
        };
    decoder.setJwtValidator(
        new DelegatingOAuth2TokenValidator<>(
            JwtValidators.createDefaultWithIssuer(issuer), session));
    return decoder;
  }

  private static OAuth2TokenValidatorResult invalid() {
    return OAuth2TokenValidatorResult.failure(
        new OAuth2Error("invalid_token", "Sessão expirada", null));
  }

  @Bean
  SecurityFilterChain security(
      HttpSecurity http,
      ObjectMapper mapper,
      @org.springframework.beans.factory.annotation.Qualifier("cors") CorsConfigurationSource cors)
      throws Exception {
    var roles = new JwtGrantedAuthoritiesConverter();
    roles.setAuthoritiesClaimName("roles");
    roles.setAuthorityPrefix("ROLE_");
    var converter = new JwtAuthenticationConverter();
    converter.setJwtGrantedAuthoritiesConverter(roles);
    http.csrf(c -> c.disable())
        .cors(c -> c.configurationSource(cors))
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(
            a ->
                a.requestMatchers(
                        "/actuator/health", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html")
                    .permitAll()
                    .requestMatchers(
                        org.springframework.http.HttpMethod.GET,
                        "/m/*",
                        "/app",
                        "/app/**",
                        "/.well-known/assetlinks.json",
                        "/v1/waitlist")
                    .permitAll()
                    .requestMatchers(
                        org.springframework.http.HttpMethod.POST,
                        "/v1/auth/anonymous",
                        "/v1/auth/register",
                        "/v1/auth/login",
                        "/v1/auth/refresh",
                        "/v1/auth/forgot-password",
                        "/v1/auth/reset-password",
                        "/v1/auth/supabase",
                        "/v1/waitlist")
                    .permitAll()
                    .requestMatchers("/v1/admin/**", "/actuator/**")
                    .hasRole("ADMIN")
                    .anyRequest()
                    .authenticated())
        .oauth2ResourceServer(
            o ->
                o.jwt(j -> j.jwtAuthenticationConverter(converter))
                    .authenticationEntryPoint(
                        (req, res, e) -> {
                          res.setStatus(401);
                          res.setContentType("application/json;charset=UTF-8");
                          mapper.writeValue(
                              res.getOutputStream(),
                              Errors.body("unauthorized", "Entre novamente para continuar."));
                        }))
        .exceptionHandling(
            e ->
                e.authenticationEntryPoint(
                        (req, res, x) -> {
                          res.setStatus(401);
                          res.setContentType("application/json;charset=UTF-8");
                          mapper.writeValue(
                              res.getOutputStream(),
                              Errors.body("unauthorized", "Entre novamente para continuar."));
                        })
                    .accessDeniedHandler(
                        (req, res, x) -> {
                          res.setStatus(403);
                          res.setContentType("application/json;charset=UTF-8");
                          mapper.writeValue(
                              res.getOutputStream(),
                              Errors.body("forbidden", "Sua conta não tem acesso a essa ação."));
                        }));
    return http.build();
  }

  @Bean
  CorsConfigurationSource cors(
      @Value("${radar.security.cors-origins}") String origins,
      @Value("${radar.admin.site-origins:*}") String adminOrigins) {
    var c = new CorsConfiguration();
    // O PWA em /app/ chama a API pelo endereço público; atrás do proxy da Discloud o Spring
    // não percebe que é a mesma origem, então ela entra sempre na lista.
    var allowed =
        new java.util.ArrayList<>(Arrays.stream(origins.split(",")).map(String::trim).toList());
    if (!allowed.contains(br.com.radar.content.SharedArticleController.HOST))
      allowed.add(br.com.radar.content.SharedArticleController.HOST);
    c.setAllowedOrigins(allowed);
    c.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
    c.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", "Accept-Language"));
    c.setMaxAge(3600L);
    var source = new UrlBasedCorsConfigurationSource();
    // O painel de administração mora em outro site (repositório próprio) e só usa token Bearer,
    // sem cookies: login, sessão, /v1/me e as rotas do painel aceitam essas origens.
    var admin = new CorsConfiguration(c);
    admin.setAllowedOrigins(null);
    admin.setAllowedOriginPatterns(
        Arrays.stream(adminOrigins.split(","))
            .map(String::trim)
            .filter(o -> !o.isEmpty())
            .toList());
    admin.setAllowCredentials(false);
    for (var path :
        List.of(
            "/v1/admin/metrics",
            "/v1/admin/waitlist",
            "/v1/auth/login",
            "/v1/auth/refresh",
            "/v1/auth/logout",
            "/v1/me")) source.registerCorsConfiguration(path, admin);
    source.registerCorsConfiguration("/**", c);
    return source;
  }
}
