package com.hhl.wms.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.hhl.wms.TestcontainersConfiguration;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Đăng nhập + bảo vệ API trên app thật (Security + DB seed V3). Test plan AU-01 → AU-08. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({TestcontainersConfiguration.class, AuthIT.MeController.class})
class AuthIT {

    @Autowired MockMvc mvc;
    @Autowired JwtEncoder jwtEncoder;

    @Test
    void au01_adminLogsInAnyWarehouse() throws Exception {
        login("admin", "Admin@123", "k-ss")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SYSS-0001"))
                .andExpect(jsonPath("$.data.warehouse.code").value("K-SS"))
                .andExpect(jsonPath("$.data.managedWarehouseCodes.length()").value(20))
                .andExpect(jsonPath("$.data.expiresIn").value(28800));
    }

    @Test
    void au02_user03CannotUseOtherWarehouse() throws Exception {
        login("user03", "User@123", "K-TTT")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SYSS-2001"))
                .andExpect(jsonPath("$.message").value("Thông tin đăng nhập chưa chính xác"));
    }

    @Test
    void unknownUserIsSyss2000() throws Exception {
        login("nobody", "x", "K-SS")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SYSS-2000"));
    }

    @Test
    void missingFieldsReturnAllErrors() throws Exception {
        login(" ", "", "K-TOO-LONG-CODE")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(3))
                .andExpect(jsonPath("$.errors[?(@.field=='username')].code").value("SYSS-0011"))
                .andExpect(jsonPath("$.errors[?(@.field=='password')].code").value("SYSS-0011"))
                .andExpect(
                        jsonPath("$.errors[?(@.field=='warehouseCode')].code").value("SYSS-0003"));
    }

    /** C-04: trim rồi mới đếm độ dài, nên mã kho thừa khoảng trắng không bị SYSS-0003. */
    @Test
    void lengthIsCheckedAfterTrim() throws Exception {
        login("  user01  ", "User@123", "    k-md        ")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.warehouse.code").value("K-MD"));
    }

    @Test
    void tokenFromLoginOpensProtectedApi() throws Exception {
        String body =
                login("user01", "User@123", "k-md").andReturn().getResponse().getContentAsString();
        String token = body.replaceAll(".*\"accessToken\":\"([^\"]+)\".*", "$1");

        mvc.perform(get("/api/test/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("user01"))
                .andExpect(jsonPath("$.warehouseCode").value("K-MD"));
    }

    @Test
    void au03_noToken() throws Exception {
        expectUnauthorized(mvc.perform(get("/api/test/me")));
    }

    @Test
    void au04_expiredToken() throws Exception {
        Instant past = Instant.now().minusSeconds(3 * 3600);
        String token =
                sign(jwtEncoder, past, past.plusSeconds(3600), Map.of("uid", 1, "wh", "K-SS"));
        expectUnauthorized(call(token));
    }

    @Test
    void au05_wrongSignature() throws Exception {
        var otherKey =
                new SecretKeySpec(
                        "another-secret-0123456789abcdef0123456789"
                                .getBytes(StandardCharsets.UTF_8),
                        "HmacSHA256");
        String token =
                sign(
                        new NimbusJwtEncoder(new ImmutableSecret<>(otherKey)),
                        Instant.now(),
                        Instant.now().plusSeconds(3600),
                        Map.of("uid", 1, "wh", "K-SS"));
        expectUnauthorized(call(token));
    }

    @Test
    void au06_missingUid() throws Exception {
        expectUnauthorized(call(validSigned(Map.of("wh", "K-SS"))));
    }

    @Test
    void au07_missingWarehouse() throws Exception {
        expectUnauthorized(call(validSigned(Map.of("uid", 1))));
    }

    @Test
    void au08_healthIsPublic() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    private ResultActions login(String username, String password, String wh) throws Exception {
        String json =
                """
                {"username":"%s","password":"%s","warehouseCode":"%s"}
                """
                        .formatted(username, password, wh);
        return mvc.perform(
                post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions call(String token) throws Exception {
        return mvc.perform(get("/api/test/me").header("Authorization", "Bearer " + token));
    }

    private String validSigned(Map<String, Object> claims) {
        return sign(jwtEncoder, Instant.now(), Instant.now().plusSeconds(3600), claims);
    }

    private static String sign(
            JwtEncoder encoder, Instant iat, Instant exp, Map<String, Object> extra) {
        JwtClaimsSet.Builder claims =
                JwtClaimsSet.builder().subject("admin").issuedAt(iat).expiresAt(exp);
        extra.forEach(claims::claim);
        return encoder.encode(
                        JwtEncoderParameters.from(
                                JwsHeader.with(MacAlgorithm.HS256).build(), claims.build()))
                .getTokenValue();
    }

    private static void expectUnauthorized(ResultActions result) throws Exception {
        result.andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SYSS-0002"));
    }

    /** Endpoint chỉ có trong test để soi principal mà converter dựng ra. */
    @TestConfiguration
    @RestController
    static class MeController {

        @GetMapping("/api/test/me")
        CurrentUser me(@AuthenticationPrincipal CurrentUser user) {
            return user;
        }
    }
}
