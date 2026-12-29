package com.hhl.wms.common.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.hhl.wms.common.ErrorCode;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Test plan UT-VAL (VAL-01 → VAL-20). */
class OrderInputValidatorTest {

    private static final PartyInput VALID =
            new PartyInput(
                    "NCC Ví Dụ C",
                    "Số 5 đường Ví Dụ, tỉnh Không Có Thật",
                    "0000000103",
                    "ncc-c@example.com",
                    "21.0133",
                    "105.8133");

    @Test
    void val01_boundaryValuesAreValid() {
        PartyInput supplier =
                new PartyInput(
                        "a".repeat(50),
                        "b".repeat(200),
                        "00000000103",
                        "a".repeat(38) + "@example.com", // 50 ký tự
                        "-90.000000000000000", // 15 chữ số thập phân
                        "180");
        PartyInput receiver =
                new PartyInput(
                        "BNH Ví Dụ C", "Số 6 đường Ví Dụ", "0", "", "90", "-180.000000000000000");

        assertThat(supplier.email()).hasSize(50);
        assertThat(OrderInputValidator.validate(supplier, receiver)).isEmpty();
        // SĐT giữ dạng chuỗi nên không mất số 0 đầu khi lưu.
        assertThat(supplier.normalized().phone()).isEqualTo("00000000103");
        assertThat(receiver.normalized().email()).isNull();
    }

    static List<Arguments> singleFieldCases() {
        return List.of(
                Arguments.of(
                        "VAL-02",
                        field(p -> withName(p, "  ")),
                        PartyField.NAME,
                        ErrorCode.SYSS_0011),
                Arguments.of(
                        "VAL-03",
                        field(p -> withName(p, "a".repeat(51))),
                        PartyField.NAME,
                        ErrorCode.SYSS_0003),
                Arguments.of(
                        "VAL-04",
                        field(p -> withAddress(p, null)),
                        PartyField.ADDRESS,
                        ErrorCode.SYSS_0011),
                Arguments.of(
                        "VAL-05",
                        field(p -> withAddress(p, "a".repeat(201))),
                        PartyField.ADDRESS,
                        ErrorCode.SYSS_0003),
                Arguments.of(
                        "VAL-06",
                        field(p -> withPhone(p, "")),
                        PartyField.PHONE,
                        ErrorCode.SYSS_0011),
                Arguments.of(
                        "VAL-07",
                        field(p -> withPhone(p, "012345678901")),
                        PartyField.PHONE,
                        ErrorCode.SYSS_0003),
                Arguments.of(
                        "VAL-08",
                        field(p -> withPhone(p, "00a0000103")),
                        PartyField.PHONE,
                        ErrorCode.SYSS_0004),
                Arguments.of(
                        "VAL-09",
                        field(p -> withEmail(p, "ncc-c.example.com")),
                        PartyField.EMAIL,
                        ErrorCode.SYSS_0005),
                Arguments.of(
                        "VAL-10",
                        field(p -> withEmail(p, "a".repeat(39) + "@example.com")),
                        PartyField.EMAIL,
                        ErrorCode.SYSS_0003),
                Arguments.of(
                        "VAL-11",
                        field(p -> withLat(p, "")),
                        PartyField.LATITUDE,
                        ErrorCode.SYSS_0011),
                Arguments.of(
                        "VAL-12",
                        field(p -> withLat(p, "abc")),
                        PartyField.LATITUDE,
                        ErrorCode.SYSS_0005),
                Arguments.of(
                        "VAL-13",
                        field(p -> withLat(p, "-90.000000000000001")),
                        PartyField.LATITUDE,
                        ErrorCode.SYSS_0006),
                Arguments.of(
                        "VAL-14",
                        field(p -> withLat(p, "90.000000000000001")),
                        PartyField.LATITUDE,
                        ErrorCode.SYSS_0007),
                Arguments.of(
                        "VAL-15",
                        field(p -> withLon(p, null)),
                        PartyField.LONGITUDE,
                        ErrorCode.SYSS_0011),
                Arguments.of(
                        "VAL-16",
                        field(p -> withLon(p, "abc")),
                        PartyField.LONGITUDE,
                        ErrorCode.SYSS_0005),
                Arguments.of(
                        "VAL-17",
                        field(p -> withLon(p, "-180.000000000000001")),
                        PartyField.LONGITUDE,
                        ErrorCode.SYSS_0006),
                Arguments.of(
                        "VAL-18",
                        field(p -> withLon(p, "180.000000000000001")),
                        PartyField.LONGITUDE,
                        ErrorCode.SYSS_0007),
                // Bổ sung: quá 15 chữ số thập phân, dấu phẩy thập phân, dạng khoa học → sai định
                // dạng.
                Arguments.of(
                        "LAT-16dp",
                        field(p -> withLat(p, "21.0000000000000001")),
                        PartyField.LATITUDE,
                        ErrorCode.SYSS_0005),
                Arguments.of(
                        "LAT-comma",
                        field(p -> withLat(p, "21,5")),
                        PartyField.LATITUDE,
                        ErrorCode.SYSS_0005),
                Arguments.of(
                        "LON-exp",
                        field(p -> withLon(p, "1e2")),
                        PartyField.LONGITUDE,
                        ErrorCode.SYSS_0005));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("singleFieldCases")
    void supplierFieldError(
            String id, UnaryOperator<PartyInput> change, PartyField field, ErrorCode code) {
        List<OrderFieldError> errors = OrderInputValidator.validate(change.apply(VALID), VALID);

        assertThat(errors).containsExactly(new OrderFieldError(PartyRole.SUPPLIER, field, code));
    }

    @Test
    void val19_receiverUsesSameRulesAndPath() {
        List<OrderFieldError> errors =
                OrderInputValidator.validate(VALID, withName(VALID, "a".repeat(51)));

        assertThat(errors)
                .singleElement()
                .satisfies(e -> {
                    assertThat(e.code()).isEqualTo(ErrorCode.SYSS_0003);
                    assertThat(e.path()).isEqualTo("receiver.name");
                    assertThat(e.columnLabel()).isEqualTo("Tên BNH");
                });
    }

    @Test
    void val20_returnsAllErrorsNotOnlyTheFirst() {
        List<OrderFieldError> errors =
                OrderInputValidator.validate(
                        withName(VALID, "a".repeat(51)), withEmail(VALID, "ncc-c.example.com"));

        assertThat(errors)
                .extracting(OrderFieldError::columnLabel, OrderFieldError::code)
                .containsExactly(
                        tuple("Tên NCC", ErrorCode.SYSS_0003),
                        tuple("Email BNH", ErrorCode.SYSS_0005));
    }

    @Test
    void nullPartyReportsEveryRequiredField() {
        assertThat(OrderInputValidator.validateParty(null))
                .containsOnlyKeys(
                        PartyField.NAME,
                        PartyField.ADDRESS,
                        PartyField.PHONE,
                        PartyField.LATITUDE,
                        PartyField.LONGITUDE)
                .allSatisfy((f, code) -> assertThat(code).isEqualTo(ErrorCode.SYSS_0011));
    }

    @Test
    void lengthCountsCharactersNotUtf16Units() {
        // 50 ký tự tiếng Việt có dấu (dựng sẵn) và emoji (2 UTF-16) vẫn là 50 ký tự như
        // VARCHAR(50).
        assertThat(
                        OrderInputValidator.validateParty(
                                withName(VALID, "Ư".repeat(25) + "😀".repeat(25))))
                .isEmpty();
    }

    /** Copy từ web sang Excel hay dính U+00A0; FE trim được nên BE cũng phải trim được. */
    @Test
    void trimsNonBreakingSpaceLikeTheFrontend() {
        PartyInput pasted =
                new PartyInput(
                        "\u00A0An\u00A0",
                        "Số 6 đường Ví Dụ",
                        "0000000103\u00A0",
                        "bnh-c@example.com\u00A0",
                        "\uFEFF21.0133",
                        "105.8133");
        assertThat(OrderInputValidator.validateParty(pasted)).isEmpty();
        assertThat(pasted.normalized().name()).isEqualTo("An");
        assertThat(pasted.normalized().phone()).isEqualTo("0000000103");

        assertThat(OrderInputValidator.validateParty(withName(VALID, "\u00A0 \u00A0")))
                .containsExactly(Map.entry(PartyField.NAME, ErrorCode.SYSS_0011));
    }

    /** Chuỗi rất dài phải ra lỗi field: không tràn stack (email), không chiếm CPU (tọa độ). */
    @Test
    @Timeout(5)
    void veryLongInputIsAFieldErrorNotACrash() {
        assertThat(OrderInputValidator.checkEmail("a@a" + ".a".repeat(500_000)))
                .isEqualTo(ErrorCode.SYSS_0003);
        assertThat(OrderInputValidator.checkEmail("a@a" + ".a".repeat(500_000) + "."))
                .isEqualTo(ErrorCode.SYSS_0005);

        BigDecimal limit = BigDecimal.valueOf(90);
        String digits = "9".repeat(1_000_000);
        assertThat(OrderInputValidator.checkCoordinate(digits, limit))
                .isEqualTo(ErrorCode.SYSS_0007);
        assertThat(OrderInputValidator.checkCoordinate("-" + digits, limit))
                .isEqualTo(ErrorCode.SYSS_0006);
        assertThat(OrderInputValidator.checkCoordinate("0".repeat(1_000_000) + "x", limit))
                .isEqualTo(ErrorCode.SYSS_0005);
        assertThat(OrderInputValidator.checkCoordinate("0".repeat(1_000_000) + "21.5", limit))
                .isNull();
    }

    private static UnaryOperator<PartyInput> field(UnaryOperator<PartyInput> f) {
        return f;
    }

    private static PartyInput withName(PartyInput p, String v) {
        return new PartyInput(v, p.address(), p.phone(), p.email(), p.latitude(), p.longitude());
    }

    private static PartyInput withAddress(PartyInput p, String v) {
        return new PartyInput(p.name(), v, p.phone(), p.email(), p.latitude(), p.longitude());
    }

    private static PartyInput withPhone(PartyInput p, String v) {
        return new PartyInput(p.name(), p.address(), v, p.email(), p.latitude(), p.longitude());
    }

    private static PartyInput withEmail(PartyInput p, String v) {
        return new PartyInput(p.name(), p.address(), p.phone(), v, p.latitude(), p.longitude());
    }

    private static PartyInput withLat(PartyInput p, String v) {
        return new PartyInput(p.name(), p.address(), p.phone(), p.email(), v, p.longitude());
    }

    private static PartyInput withLon(PartyInput p, String v) {
        return new PartyInput(p.name(), p.address(), p.phone(), p.email(), p.latitude(), v);
    }
}
