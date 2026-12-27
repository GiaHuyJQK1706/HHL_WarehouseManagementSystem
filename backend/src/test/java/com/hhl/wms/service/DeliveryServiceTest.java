package com.hhl.wms.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.hhl.wms.common.ApiResponse.FieldErrorItem;
import com.hhl.wms.common.BusinessException;
import com.hhl.wms.common.ErrorCode;
import com.hhl.wms.common.HistoryEntry;
import com.hhl.wms.common.OrderHistoryWriter;
import com.hhl.wms.config.ClockConfig;
import com.hhl.wms.dto.order.DeliveryRequest;
import com.hhl.wms.dto.order.DeliveryResponse;
import com.hhl.wms.entity.OrderStatus;
import com.hhl.wms.repository.DeliveryRepository;
import com.hhl.wms.repository.DeliveryRepository.LockedOrder;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

/**
 * F-08 mức service (test plan DL-01 → DL-08). Khóa và SQL thật kiểm ở {@code DeliveryConcurrencyIT}
 * và {@code OrderDeliveryIT}.
 */
class DeliveryServiceTest {

    private static final String CODE = "DH-261129-00041";
    private static final long ORDER_ID = 41;
    private static final long WH_ID = 7;
    private static final DeliveryRequest SUCCESS = new DeliveryRequest("SUCCESS", null);
    private static final DeliveryRequest FAILED_LD2 = new DeliveryRequest("FAILED", "LD2");

    private final DeliveryRepository repo = mock(DeliveryRepository.class);
    private final OrderHistoryWriter history = mock(OrderHistoryWriter.class);
    private final WarehouseCapacityService capacity = mock(WarehouseCapacityService.class);
    private final Clock clock =
            Clock.fixed(Instant.parse("2026-11-30T09:45:12Z"), ClockConfig.ZONE);
    private final OffsetDateTime now = OffsetDateTime.now(clock);

    private final DeliveryService service = new DeliveryService(repo, history, capacity, clock);

    @BeforeEach
    void knownReason() {
        when(repo.failReasonExists("LD2")).thenReturn(true);
    }

    /** DL-01, DL-02: từ 1 hoặc 3 → 2, trả đúng 1 chỗ cho kho của đơn. */
    @ParameterizedTest
    @EnumSource(names = {"STORED", "FAILED"})
    void successMovesOrderToDeliveredAndFreesOneSlot(OrderStatus from) {
        givenOrder(from);
        when(repo.updateResult(ORDER_ID, OrderStatus.DELIVERED, now)).thenReturn(1);

        DeliveryResponse res = service.confirm(CODE, SUCCESS, "user01");

        assertThat(res).isEqualTo(new DeliveryResponse(CODE, 2, "Giao thành công", now, 1));
        verify(history).write(HistoryEntry.delivered(ORDER_ID, WH_ID, "user01", now));
        verify(capacity).release(WH_ID, 1, now);
    }

    /** DL-03, DL-04: từ 1 hoặc 3 → 3, lịch sử có lý do, số chỗ kho giữ nguyên. */
    @ParameterizedTest
    @EnumSource(names = {"STORED", "FAILED"})
    void failureKeepsTheSlotAndRecordsReason(OrderStatus from) {
        givenOrder(from);
        when(repo.updateResult(ORDER_ID, OrderStatus.FAILED, now)).thenReturn(2);

        DeliveryResponse res = service.confirm(CODE, FAILED_LD2, "user01");

        assertThat(res).isEqualTo(new DeliveryResponse(CODE, 3, "Giao thất bại", now, 2));
        verify(history).write(HistoryEntry.failed(ORDER_ID, WH_ID, "LD2", "user01", now));
        verifyNoInteractions(capacity);
    }

    /** DL-05, DL-06, DL-07. */
    @ParameterizedTest
    @EnumSource(names = {"NEW", "DELIVERED", "RETURNED"})
    void otherStatusesAreRejected(OrderStatus status) {
        givenOrder(status);
        assertRejected(CODE, SUCCESS, ErrorCode.SYSS_1101, HttpStatus.CONFLICT);
        assertRejected(CODE, FAILED_LD2, ErrorCode.SYSS_1101, HttpStatus.CONFLICT);
    }

    /** DL-08. */
    @Test
    void unknownOrder() {
        when(repo.lockByCode(CODE)).thenReturn(Optional.empty());
        assertRejected(CODE, SUCCESS, ErrorCode.SYSS_1100, HttpStatus.NOT_FOUND);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DH-1", "dh-261129-00041", "abc"})
    void malformedCodeIsNotFoundWithoutLocking(String code) {
        assertRejected(code, SUCCESS, ErrorCode.SYSS_1100, HttpStatus.NOT_FOUND);
        verify(repo, never()).lockByCode(any());
    }

    /** Mã lý do lạ → 400 SYSS-0005 dưới field failReasonCode, kiểm trước khi khóa đơn. */
    @Test
    void unknownReasonIsAFieldErrorCheckedBeforeLocking() {
        assertThatThrownBy(
                        () -> service.confirm(CODE, new DeliveryRequest("FAILED", "LD9"), "user01"))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        e -> {
                            assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                            assertThat(e.getErrorCode()).isEqualTo(ErrorCode.SYSS_0002);
                            assertThat(e.getErrors())
                                    .extracting(FieldErrorItem::field, FieldErrorItem::code)
                                    .containsExactly(tuple("failReasonCode", "SYSS-0005"));
                        });
        verify(repo, never()).lockByCode(any());
    }

    /** SUCCESS thì bỏ qua failReasonCode, kể cả mã không tồn tại. */
    @Test
    void reasonIsIgnoredOnSuccess() {
        givenOrder(OrderStatus.STORED);
        service.confirm(CODE, new DeliveryRequest("SUCCESS", "LD9"), "user01");
        verify(repo, never()).failReasonExists(any());
        verify(history).write(HistoryEntry.delivered(ORDER_ID, WH_ID, "user01", now));
    }

    private void givenOrder(OrderStatus status) {
        Long warehouseId = status == OrderStatus.NEW ? null : WH_ID;
        when(repo.lockByCode(CODE))
                .thenReturn(Optional.of(new LockedOrder(ORDER_ID, status, warehouseId)));
    }

    /** Bị từ chối thì không ghi gì. */
    private void assertRejected(
            String code, DeliveryRequest req, ErrorCode error, HttpStatus status) {
        assertThatThrownBy(() -> service.confirm(code, req, "user01"))
                .isInstanceOfSatisfying(
                        BusinessException.class,
                        e -> {
                            assertThat(e.getErrorCode()).isEqualTo(error);
                            assertThat(e.getStatus()).isEqualTo(status);
                        });
        verify(repo, never()).updateResult(anyLong(), any(), any());
        verify(capacity, never()).release(anyLong(), anyInt(), any());
        verifyNoInteractions(history);
    }
}
