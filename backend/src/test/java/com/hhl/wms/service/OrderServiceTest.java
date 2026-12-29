package com.hhl.wms.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hhl.wms.common.BusinessException;
import com.hhl.wms.common.ErrorCode;
import com.hhl.wms.common.HistoryEntry;
import com.hhl.wms.common.OrderCodeGenerator;
import com.hhl.wms.common.OrderHistoryWriter;
import com.hhl.wms.common.PageResponse;
import com.hhl.wms.common.validation.PartyInput;
import com.hhl.wms.config.ClockConfig;
import com.hhl.wms.dto.order.CreateOrderRequest;
import com.hhl.wms.dto.order.CreateOrderResponse;
import com.hhl.wms.dto.order.OrderListItem;
import com.hhl.wms.dto.order.OrderSearchCriteria;
import com.hhl.wms.repository.OrderCommandRepository;
import com.hhl.wms.repository.OrderCommandRepository.NewOrder;
import com.hhl.wms.repository.OrderQueryRepository;
import com.hhl.wms.repository.OrderQueryRepository.Filter;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

/** F-02 (chuẩn hóa điều kiện, đổi mã kho, bỏ Q-LS-2 khi không cần) và F-03 ở mức service. */
class OrderServiceTest {

    private final OrderQueryRepository repo = mock(OrderQueryRepository.class);
    private final WarehouseCodeCache cache = mock(WarehouseCodeCache.class);
    private final OrderCommandRepository command = mock(OrderCommandRepository.class);
    private final OrderCodeGenerator codes = mock(OrderCodeGenerator.class);
    private final OrderHistoryWriter history = mock(OrderHistoryWriter.class);

    /** 17:30 UTC ngày 30/11 = 00:30 ngày 01/12 giờ VN: kiểm mã đơn lấy ngày theo giờ VN. */
    private final Clock clock =
            Clock.fixed(Instant.parse("2026-11-30T17:30:00Z"), ClockConfig.ZONE);

    private final OrderService service =
            new OrderService(repo, command, cache, codes, history, clock);

    /** F-06 bước 1: mã sai định dạng → 404 SYSS-1100 mà không chạm DB. */
    @ParameterizedTest
    @ValueSource(strings = {"DH-1", "dh-261129-00041", "DH-261129-00041\n", "XX-261129-00041", " "})
    void detailWithMalformedCodeIsNotFoundWithoutQuery(String code) {
        assertNotFound(code);
        verify(repo, never()).findDetail(any());
    }

    /** OR-02. */
    @Test
    void detailOfUnknownOrderIsNotFound() {
        when(repo.findDetail("DH-261129-00041")).thenReturn(Optional.empty());
        assertNotFound("DH-261129-00041");
    }

    private void assertNotFound(String code) {
        assertThatThrownBy(() -> service.getDetail(code))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        e -> {
                            assertThat(e.getErrorCode()).isEqualTo(ErrorCode.SYSS_1100);
                            assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                        });
    }

    @Test
    void defaultsToFirstPageOfTen() {
        when(repo.count(any())).thenReturn(25L);
        when(repo.findPage(any(), anyInt(), anyInt())).thenReturn(List.of());

        PageResponse<OrderListItem> res = service.search(criteria(null, null, null, null, null));

        verify(repo).findPage(any(), eq(1), eq(10));
        assertThat(res.totalItems()).isEqualTo(25);
        assertThat(res.totalPages()).isEqualTo(3);
    }

    @Test
    void normalizesKeywordsAndWarehouseCodes() {
        when(cache.idOf("K-MD")).thenReturn(Optional.of(4L));
        when(cache.idOf("K-SS")).thenReturn(Optional.of(1L));

        service.search(criteria("  dh-2512 ", " ", List.of(1, 3), List.of(" k-md", "K-SS"), 2));

        ArgumentCaptor<Filter> f = ArgumentCaptor.forClass(Filter.class);
        verify(repo).count(f.capture());
        assertThat(f.getValue())
                .isEqualTo(new Filter("dh-2512", null, List.of(1, 3), List.of(4L, 1L)));
    }

    @Test
    void emptyResultSkipsPageQuery() {
        when(repo.count(any())).thenReturn(0L);

        PageResponse<OrderListItem> res = service.search(criteria(null, null, null, null, null));

        verify(repo, never()).findPage(any(), anyInt(), anyInt());
        assertThat(res.items()).isEmpty();
        assertThat(res.totalPages()).isZero();
    }

    @Test
    void pageBeyondLastReturnsEmptyItems() {
        when(repo.count(any())).thenReturn(10L);

        PageResponse<OrderListItem> res = service.search(criteria(null, null, null, null, 2));

        verify(repo, never()).findPage(any(), anyInt(), anyInt());
        assertThat(res.items()).isEmpty();
        assertThat(res.page()).isEqualTo(2);
    }

    @Test
    void unknownWarehouseCodesReportEveryIndex() {
        when(cache.idOf(any())).thenReturn(Optional.empty());
        when(cache.idOf("K-MD")).thenReturn(Optional.of(4L));

        assertThatThrownBy(() ->
                        service.search(
                                criteria(null, null, null, List.of("K-XX", "K-MD", "K-YY"), null)))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        ex -> {
                            assertThat(ex.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                            assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.SYSS_0002);
                            assertThat(ex.getErrors())
                                    .extracting(e -> e.field() + "=" + e.code())
                                    .containsExactly(
                                            "warehouseCodes[0]=SYSS-0005",
                                            "warehouseCodes[2]=SYSS-0005");
                        });
        verify(repo, never()).count(any());
    }

    @Test
    void createUsesVietnamDateAndSameTimestampEverywhere() {
        LocalDate vnToday = LocalDate.of(2026, 12, 1);
        OffsetDateTime now = OffsetDateTime.parse("2026-12-01T00:30:00+07:00");
        when(codes.next(vnToday)).thenReturn("DH-261201-00001");
        when(command.insertNew(any(), any(), any())).thenReturn(42L);

        CreateOrderResponse res =
                service.create(
                        new CreateOrderRequest(
                                party("  NCC Ví Dụ C  ", " ncc-c@example.com "), party("An", "  ")),
                        "user01");

        assertThat(res)
                .isEqualTo(new CreateOrderResponse("DH-261201-00001", now, 0, "Đơn hàng mới"));
        // Lưu bản đã trim, email trống → null.
        verify(command)
                .insertNew(
                        new NewOrder(
                                "DH-261201-00001",
                                new PartyInput(
                                        "NCC Ví Dụ C",
                                        "Số 5 đường Ví Dụ",
                                        "0000000103",
                                        "ncc-c@example.com",
                                        "21.0133",
                                        "105.8133"),
                                new PartyInput(
                                        "An",
                                        "Số 5 đường Ví Dụ",
                                        "0000000103",
                                        null,
                                        "21.0133",
                                        "105.8133")),
                        now,
                        "user01");
        verify(history).write(HistoryEntry.created(42L, "user01", now));
    }

    @Test
    void createStopsWhenDailyLimitReached() {
        when(codes.next(any())).thenThrow(BusinessException.limitExceeded("99999 đơn hàng/ngày"));

        assertThatThrownBy(() ->
                        service.create(
                                new CreateOrderRequest(party("A", null), party("B", null)), "u"))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.SYSS_0010));
        verify(command, never()).insertNew(any(), any(), any());
        verify(history, never()).write(any());
    }

    private static PartyInput party(String name, String email) {
        return new PartyInput(
                name, " Số 5 đường Ví Dụ", "0000000103 ", email, "21.0133", " 105.8133");
    }

    private static OrderSearchCriteria criteria(
            String code, String phone, List<Integer> statuses, List<String> wh, Integer page) {
        return new OrderSearchCriteria(code, phone, statuses, wh, page, null);
    }
}
