package com.hhl.wms.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ProdConfigValidatorTest {

    private static final String SECRET_32 = "0123456789abcdef0123456789abcdef";

    @Test
    void validProdConfigHasNoError() {
        AppProperties app =
                new AppProperties(
                        "https://wms.example.com", new AppProperties.Jwt(SECRET_32, 28800));

        assertThat(ProdConfigValidator.validate(app, "smtp.company")).isEmpty();
    }

    @Test
    void localhostPublicUrlIsRejected() {
        AppProperties app =
                new AppProperties(
                        "https://localhost:5173", new AppProperties.Jwt(SECRET_32, 28800));

        assertThat(ProdConfigValidator.validate(app, "smtp.company"))
                .singleElement()
                .asString()
                .contains("APP_PUBLIC_URL");
    }
}
