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
import com.hhl.wms.common.PageResponse;
import com.hhl.wms.dto.order.OrderListItem;
import com.hhl.wms.dto.order.OrderSearchCriteria;
import com.hhl.wms.repository.OrderQueryRepository;
import com.hhl.wms.repository.OrderQueryRepository.Filter;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

/** F-02 ở mức service: chuẩn hóa điều kiện, đổi mã kho, bỏ Q-LS-2 khi không cần. */
class OrderServiceTest {

    private final OrderQueryRepository repo = mock(OrderQueryRepository.class);
    private final WarehouseCodeCache cache = mock(WarehouseCodeCache.class);
    private final OrderService service = new OrderService(repo, cache);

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

    private static OrderSearchCriteria criteria(
            String code, String phone, List<Integer> statuses, List<String> wh, Integer page) {
        return new OrderSearchCriteria(code, phone, statuses, wh, page, null);
    }
}
