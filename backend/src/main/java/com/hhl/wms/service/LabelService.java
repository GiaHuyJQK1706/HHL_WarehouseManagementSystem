package com.hhl.wms.service;

import com.hhl.wms.common.ApiResponse.FieldErrorItem;
import com.hhl.wms.common.BusinessException;
import com.hhl.wms.common.ErrorCode;
import com.hhl.wms.common.OrderCodeGenerator;
import com.hhl.wms.config.AppProperties;
import com.hhl.wms.dto.label.LabelFile;
import com.hhl.wms.dto.label.LabelOrder;
import com.hhl.wms.file.LabelWorkbook;
import com.hhl.wms.repository.LabelRepository;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** F-07 Xuất nhãn (thiết kế 2.7.7, FR-07). Chỉ đọc, không đổi trạng thái đơn. */
@Service
public class LabelService {

    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final LabelRepository labels;
    private final AppProperties app;
    private final Clock clock;

    public LabelService(LabelRepository labels, AppProperties app, Clock clock) {
        this.labels = labels;
        this.app = app;
        this.clock = clock;
    }

    /**
     * Xuất nhãn cho các đơn, mỗi đơn 1 sheet theo thứ tự gửi lên, mã trùng chỉ in 1 lần. Chỉ cần 1
     * đơn không hợp lệ thì báo lỗi cả lần xuất (Q-11).
     *
     * @param orderCodes 1–10 mã khác nhau, đã qua {@code @Valid LabelRequest}
     * @throws BusinessException 404 SYSS-1100 có mã không tồn tại; 409 SYSS-0014 có đơn không ở
     *     trạng thái 1 hoặc 3. {@code errors[]} liệt kê đủ các mã sai
     */
    public LabelFile export(List<String> orderCodes) {
        Map<String, Integer> positions = firstPositions(orderCodes);
        // Mã sai định dạng chắc chắn không có trong DB: không truy vấn, tính là không tồn tại.
        List<String> wellFormed =
                positions.keySet().stream().filter(OrderCodeGenerator::isValid).toList();
        Map<String, LabelOrder> found =
                labels.findByCodes(wellFormed).stream()
                        .collect(Collectors.toMap(LabelOrder::orderCode, Function.identity()));

        rejectIfAny(positions, code -> !found.containsKey(code), BusinessException::orderNotFound);
        rejectIfAny(
                positions,
                code -> !found.get(code).status().canPrintLabel(),
                BusinessException::labelNotAllowed);

        OffsetDateTime now = OffsetDateTime.now(clock);
        List<LabelOrder> orders = positions.keySet().stream().map(found::get).toList();
        return new LabelFile(
                "Labels_" + now.format(FILE_DATE) + ".xlsx",
                LabelWorkbook.write(orders, app.publicUrl(), now));
    }

    /** Mã đơn → vị trí xuất hiện đầu tiên trong request; {@code LinkedHashMap} giữ thứ tự chọn. */
    private static Map<String, Integer> firstPositions(List<String> orderCodes) {
        Map<String, Integer> positions = new LinkedHashMap<>();
        for (int i = 0; i < orderCodes.size(); i++) {
            positions.putIfAbsent(orderCodes.get(i), i);
        }
        return positions;
    }

    /** Có mã nào thỏa {@code invalid} thì ném lỗi, kèm {@code errors[]} liệt kê mọi mã đó. */
    private static void rejectIfAny(
            Map<String, Integer> positions,
            Predicate<String> invalid,
            Supplier<BusinessException> error) {
        List<String> codes = positions.keySet().stream().filter(invalid).toList();
        if (codes.isEmpty()) {
            return;
        }
        BusinessException ex = error.get();
        ErrorCode reason = ex.getErrorCode();
        throw ex.withErrors(
                codes.stream()
                        .map(code ->
                                new FieldErrorItem(
                                        "orderCodes[" + positions.get(code) + "]",
                                        reason.code(),
                                        reason.message() + ": " + code))
                        .toList());
    }
}
