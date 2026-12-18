package com.hhl.wms.security;

import java.util.List;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * JWT đã kiểm tra chữ ký + hạn → {@code Authentication} có principal là {@link CurrentUser}.
 *
 * <p>Mọi tài khoản cùng 1 vai trò {@code ROLE_USER} (PQ-01). Claim bắt buộc đã được validator của
 * {@code JwtDecoder} chặn trước, nên ở đây có thể đọc thẳng.
 */
@Component
public class CurrentUserConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    static final List<SimpleGrantedAuthority> AUTHORITIES =
            List.of(new SimpleGrantedAuthority("ROLE_USER"));

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        // uid ký dạng số; Nimbus trả Long, nhưng đọc qua Number cho chắc chắn.
        Number uid = jwt.getClaim(JwtClaims.USER_ID);
        CurrentUser user =
                new CurrentUser(
                        uid.longValue(),
                        jwt.getSubject(),
                        jwt.getClaimAsString(JwtClaims.WAREHOUSE));
        // Constructor 3 tham số tạo token đã xác thực (authenticated = true); credentials là JWT.
        return new UsernamePasswordAuthenticationToken(user, jwt, AUTHORITIES);
    }
}
