package com.hhl.wms.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

/** Test plan CM-01. Tọa độ lấy từ V2__seed_master_data.sql. */
class DistanceUtilTest {

    private static final double TTT_LAT = 21.027661501460578;
    private static final double TTT_LON = 105.78492171249927;

    @Test
    void distanceFromTonThatThuyetToSocSonIsAbout28Km() {
        double km =
                DistanceUtil.distanceKm(TTT_LAT, TTT_LON, 21.270158427648912, 105.85541352650213);

        assertThat(km).isCloseTo(27.9, within(0.1));
    }

    @Test
    void samePointIsZero() {
        assertThat(DistanceUtil.distanceKm(TTT_LAT, TTT_LON, TTT_LAT, TTT_LON)).isZero();
    }
}
