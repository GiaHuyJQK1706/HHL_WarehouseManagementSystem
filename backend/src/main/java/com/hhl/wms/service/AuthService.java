package com.hhl.wms.service;

import com.hhl.wms.common.BusinessException;
import com.hhl.wms.common.ErrorCode;
import com.hhl.wms.config.AppProperties;
import com.hhl.wms.dto.auth.LoginRequest;
import com.hhl.wms.dto.auth.LoginResponse;
import com.hhl.wms.dto.auth.LoginResponse.UserInfo;
import com.hhl.wms.dto.auth.LoginResponse.WarehouseInfo;
import com.hhl.wms.entity.User;
import com.hhl.wms.entity.Warehouse;
import com.hhl.wms.repository.UserRepository;
import com.hhl.wms.repository.WarehouseRepository;
import com.hhl.wms.security.JwtClaims;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-01 Đăng nhập (thiết kế 2.7.1): username + mật khẩu + mã kho → JWT 8 giờ.
 *
 * <p>Sai mật khẩu và mã kho không thuộc user / không tồn tại dùng chung SYSS-2001, để không lộ user
 * quản lý kho nào (2.11.2). Mỗi lần sai log WARN {@code LOGIN_FAIL} (2.11.4), không ghi mật khẩu.
 */
@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    static final String TOKEN_TYPE = "Bearer";

    private final UserRepository users;
    private final WarehouseRepository warehouses;
    private final PasswordEncoder passwordEncoder;
    private final JwtEncoder jwtEncoder;
    private final Clock clock;
    private final long expiresInSeconds;

    public AuthService(
            UserRepository users,
            WarehouseRepository warehouses,
            PasswordEncoder passwordEncoder,
            JwtEncoder jwtEncoder,
            Clock clock,
            AppProperties app) {
        this.users = users;
        this.warehouses = warehouses;
        this.passwordEncoder = passwordEncoder;
        this.jwtEncoder = jwtEncoder;
        this.clock = clock;
        this.expiresInSeconds = app.jwt().expiresInSeconds();
    }

    @Transactional(readOnly = true)
    public LoginResponse login(LoginRequest req, String clientIp) {
        String username = req.username();
        String warehouseCode = req.warehouseCode();

        User user =
                users.findByUsername(username)
                        .orElseThrow(() -> fail(ErrorCode.SYSS_2000, username, clientIp, "user"));

        // Theo sequence F-01: lấy kho của user rồi xét chung 1 điều kiện. Sai mật khẩu hay sai kho
        // đều là SYSS-2001 nên client không phân biệt được (2.11.2); log vẫn ghi rõ lý do.
        List<Warehouse> managed = warehouses.findManagedBy(user.getId());
        if (!passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw fail(ErrorCode.SYSS_2001, username, clientIp, "password");
        }
        Warehouse current =
                managed.stream()
                        .filter(w -> w.getCode().equals(warehouseCode))
                        .findFirst()
                        .orElseThrow(
                                () -> fail(ErrorCode.SYSS_2001, username, clientIp, "warehouse"));

        return new LoginResponse(
                issueToken(user, current.getCode()),
                TOKEN_TYPE,
                expiresInSeconds,
                new UserInfo(user.getUsername(), user.getFullName()),
                new WarehouseInfo(current.getCode(), current.getName()),
                managed.stream().map(Warehouse::getCode).toList());
    }

    /** Ký JWT HS256: sub = username, uid, wh, iat, exp = iat + 8h (AD-01). */
    private String issueToken(User user, String warehouseCode) {
        Instant now = clock.instant();
        JwtClaimsSet claims =
                JwtClaimsSet.builder()
                        .subject(user.getUsername())
                        .claim(JwtClaims.USER_ID, user.getId())
                        .claim(JwtClaims.WAREHOUSE, warehouseCode)
                        .issuedAt(now)
                        .expiresAt(now.plusSeconds(expiresInSeconds))
                        .build();
        // Phải ghi rõ HS256: NimbusJwtEncoder mặc định chọn RS256 và sẽ không tìm thấy khóa.
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    /** {@code reason} chỉ để log nội bộ; client chỉ thấy mã SYSS. */
    private static BusinessException fail(
            ErrorCode code, String username, String clientIp, String reason) {
        // Bỏ ký tự điều khiển: username chứa xuống dòng có thể giả thêm 1 dòng log.
        String safeName = username.replaceAll("\\p{Cntrl}", "_");
        log.warn("LOGIN_FAIL username={} ip={} reason={}", safeName, clientIp, reason);
        return new BusinessException(code, HttpStatus.UNAUTHORIZED);
    }
}
