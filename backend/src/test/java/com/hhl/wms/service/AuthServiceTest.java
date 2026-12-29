package com.hhl.wms.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.hhl.wms.common.BusinessException;
import com.hhl.wms.common.ErrorCode;
import com.hhl.wms.config.AppProperties;
import com.hhl.wms.dto.auth.LoginRequest;
import com.hhl.wms.dto.auth.LoginResponse;
import com.hhl.wms.entity.User;
import com.hhl.wms.entity.Warehouse;
import com.hhl.wms.repository.UserRepository;
import com.hhl.wms.repository.WarehouseRepository;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/** Test plan AU-U01 → AU-U05. */
class AuthServiceTest {

    private static final String SECRET = "unit-test-secret-0123456789abcdef0123456789";
    private static final Instant NOW = Instant.parse("2026-12-07T07:30:00Z");

    private final SecretKey key =
            new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    // cost 4 cho test nhanh; BCrypt.matches đọc cost từ chính hash nên không ảnh hưởng kết quả.
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final UserRepository users = mock(UserRepository.class);
    private final WarehouseRepository warehouses = mock(WarehouseRepository.class);
    private final AuthService service =
            new AuthService(
                    users,
                    warehouses,
                    encoder,
                    new NimbusJwtEncoder(new ImmutableSecret<>(key)),
                    Clock.fixed(NOW, ZoneId.of("Asia/Ho_Chi_Minh")),
                    new AppProperties("http://localhost", new AppProperties.Jwt(SECRET, 28_800)));

    private void givenUser01() {
        when(users.findByUsername("user01"))
                .thenReturn(
                        Optional.of(
                                new User(
                                        2L, "user01", encoder.encode("User@123"), "Nhân viên 01")));
        when(warehouses.findManagedBy(2L))
                .thenReturn(
                        List.of(
                                new Warehouse(5L, "K-LH", "Kho Láng Hạ"),
                                new Warehouse(6L, "K-MD", "Kho Miếu Đầm"),
                                new Warehouse(7L, "K-TTT", "Kho Tôn Thất Thuyết")));
    }

    @Test
    void auU01_unknownUsername() {
        when(users.findByUsername("ghost")).thenReturn(Optional.empty());

        assertFails(new LoginRequest("ghost", "x", "K-MD"), ErrorCode.SYSS_2000);
    }

    @Test
    void auU02_wrongPassword() {
        givenUser01();

        assertFails(new LoginRequest("user01", "wrong", "K-MD"), ErrorCode.SYSS_2001);
    }

    @Test
    void auU03_warehouseNotManagedByUser() {
        givenUser01();

        assertFails(new LoginRequest("user01", "User@123", "K-YL"), ErrorCode.SYSS_2001);
    }

    @Test
    void auU04_warehouseDoesNotExist() {
        givenUser01();

        assertFails(new LoginRequest("user01", "User@123", "K-XXX"), ErrorCode.SYSS_2001);
    }

    @Test
    void auU05_lowerCaseWarehouseCodeLogsInAndTokenHasClaims() {
        givenUser01();

        LoginResponse res = service.login(new LoginRequest(" user01 ", "User@123", " k-md "), "ip");

        assertThat(res.warehouse().code()).isEqualTo("K-MD");
        assertThat(res.managedWarehouseCodes()).containsExactly("K-LH", "K-MD", "K-TTT");
        assertThat(res.tokenType()).isEqualTo("Bearer");
        assertThat(res.expiresIn()).isEqualTo(28_800);

        // Giải mã không kiểm tra hạn (token ký ở thời điểm cố định trong quá khứ).
        NimbusJwtDecoder decoder =
                NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(jwt -> OAuth2TokenValidatorResult.success());
        Jwt jwt = decoder.decode(res.accessToken());
        assertThat(jwt.getSubject()).isEqualTo("user01");
        assertThat(((Number) jwt.getClaim("uid")).longValue()).isEqualTo(2L);
        assertThat(jwt.getClaimAsString("wh")).isEqualTo("K-MD");
        assertThat(jwt.getIssuedAt()).isEqualTo(NOW);
        assertThat(jwt.getExpiresAt()).isEqualTo(NOW.plusSeconds(8 * 3600));
    }

    @Test
    void passwordIsNotTrimmed() {
        givenUser01();

        assertFails(new LoginRequest("user01", " User@123", "K-MD"), ErrorCode.SYSS_2001);
    }

    private void assertFails(LoginRequest req, ErrorCode code) {
        assertThatThrownBy(() -> service.login(req, "127.0.0.1"))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        ex -> {
                            assertThat(ex.getErrorCode()).isEqualTo(code);
                            assertThat(ex.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
                        });
    }
}
