package com.hhl.wms.config;

import com.hhl.wms.security.CurrentUser;
import com.hhl.wms.security.CurrentUserConverter;
import com.hhl.wms.security.JwtClaims;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.SecurityContextHolderFilter;

/**
 * Khung Security (thiết kế 2.11.4): stateless JWT HS256 qua OAuth2 Resource Server.
 *
 * <p>Token hợp lệ khi đúng chữ ký HS256, còn hạn và có đủ claim {@code sub}, {@code uid} (số),
 * {@code wh}; principal của request là {@link CurrentUser}.
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(
            HttpSecurity http, JsonAuthEntryPoint entryPoint, CurrentUserConverter converter)
            throws Exception {
        return http.addFilterAfter(new RequestLogFilter(), SecurityContextHolderFilter.class)
                .csrf(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a ->
                        a.requestMatchers(HttpMethod.POST, "/api/auth/login")
                                .permitAll()
                                .requestMatchers(HttpMethod.GET, "/actuator/health/**")
                                .permitAll()
                                .anyRequest()
                                .authenticated())
                .oauth2ResourceServer(o ->
                        o.jwt(j -> j.jwtAuthenticationConverter(converter))
                                .authenticationEntryPoint(entryPoint))
                .exceptionHandling(e -> e.authenticationEntryPoint(entryPoint))
                .build();
    }

    @Bean
    SecretKey jwtSecretKey(AppProperties app) {
        return new SecretKeySpec(app.jwt().secretBytes(), "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey key) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey key) {
        NimbusJwtDecoder decoder =
                NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(jwtValidator());
        return decoder;
    }

    /**
     * exp/nbf (lệch giờ cho phép 60s, mặc định của Spring) + bắt buộc có sub, uid, wh. Thiếu claim
     * thì decoder ném lỗi → 401 SYSS-0002 qua entry point, không lọt vào converter.
     */
    static OAuth2TokenValidator<Jwt> jwtValidator() {
        return new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefault(),
                new JwtClaimValidator<String>(JwtClaimNames.SUB, s -> s != null && !s.isBlank()),
                new JwtClaimValidator<Object>(JwtClaims.USER_ID, Number.class::isInstance),
                new JwtClaimValidator<String>(JwtClaims.WAREHOUSE, s -> s != null && !s.isBlank()));
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(10);
    }
}
