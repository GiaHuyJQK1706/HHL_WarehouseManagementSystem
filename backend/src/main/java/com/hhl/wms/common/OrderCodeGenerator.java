package com.hhl.wms.common;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sinh mã đơn {@code DH-yyMMdd-XXXXX} (FR-03, AD-05, thiết kế 2.7.3 Q-CR-1).
 *
 * <p>Số thứ tự theo ngày lấy từ bảng {@code order_sequence} bằng 1 câu UPSERT nguyên tử:
 *
 * <ul>
 *   <li><b>Không trùng khi tạo đồng thời:</b> UPSERT khóa dòng của ngày đến khi transaction commit,
 *       request sau chờ rồi nhận số kế tiếp (CC-02).
 *   <li><b>Không nhảy số:</b> transaction rollback thì số đã cấp cũng rollback.
 *   <li><b>Giới hạn 99.999 đơn/ngày:</b> vượt thì vi phạm CHECK {@code ck_order_seq_range} → 400
 *       SYSS-0010 ("99999 đơn hàng/ngày").
 * </ul>
 *
 * <p>Vì khóa giữ đến khi commit, phải gọi trong transaction của nghiệp vụ (tạo đơn/import) — {@link
 * Propagation#MANDATORY} chặn việc lỡ gọi ngoài transaction.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class OrderCodeGenerator {

    public static final int MAX_PER_DAY = 99_999;
    public static final String LIMIT_TEXT = MAX_PER_DAY + " đơn hàng/ngày";

    /** Định dạng mã đơn, dùng cả để kiểm tra path {@code /api/orders/{orderCode}} (API-06). */
    public static final Pattern PATTERN = Pattern.compile("^DH-\\d{6}-\\d{5}$");

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyMMdd");

    /** SQLState PostgreSQL của vi phạm CHECK constraint. */
    private static final String CHECK_VIOLATION = "23514";

    /**
     * Cấp {@code n} số liên tiếp: lần đầu trong ngày INSERT với {@code n}, các lần sau cộng thêm
     * {@code n}. RETURNING trả số cuối, nên dải được cấp là {@code last - n + 1 .. last}.
     */
    private static final String RESERVE_SQL =
            """
            INSERT INTO order_sequence (seq_date, last_value) VALUES (?, ?)
            ON CONFLICT (seq_date) DO UPDATE
               SET last_value = order_sequence.last_value + EXCLUDED.last_value, updated_at = now()
            RETURNING last_value
            """;

    private final JdbcTemplate jdbc;

    public OrderCodeGenerator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Cấp 1 mã cho ngày {@code today} (ngày giờ VN lấy từ {@code Clock}). */
    public String next(LocalDate today) {
        return next(today, 1).getFirst();
    }

    /** Cấp {@code n} mã liên tiếp cho import (thiết kế 2.7.4 bước 5), theo thứ tự tăng dần. */
    public List<String> next(LocalDate today, int n) {
        if (n < 1 || n > MAX_PER_DAY) {
            throw BusinessException.limitExceeded(LIMIT_TEXT);
        }
        int last;
        try {
            last = jdbc.queryForObject(RESERVE_SQL, Integer.class, today, n);
        } catch (DataIntegrityViolationException ex) {
            if (isCheckViolation(ex)) {
                throw BusinessException.limitExceeded(LIMIT_TEXT);
            }
            throw ex;
        }
        int first = last - n + 1;
        return IntStream.rangeClosed(first, last).mapToObj(seq -> format(today, seq)).toList();
    }

    /**
     * {@code DH-} + yyMMdd + {@code -} + số thứ tự đệm 0 đủ 5 chữ số.
     *
     * <p>Số &gt; 99.999 → 400 SYSS-0010 "99999 đơn hàng/ngày" (CM-02); số &lt; 1 là lỗi lập trình.
     */
    public static String format(LocalDate date, int seq) {
        if (seq > MAX_PER_DAY) {
            throw BusinessException.limitExceeded(LIMIT_TEXT);
        }
        if (seq < 1) {
            throw new IllegalArgumentException("Order sequence must be >= 1: " + seq);
        }
        return "DH-%s-%05d".formatted(date.format(DATE), seq);
    }

    public static boolean isValid(String orderCode) {
        return orderCode != null && PATTERN.matcher(orderCode).matches();
    }

    private static boolean isCheckViolation(DataIntegrityViolationException ex) {
        return NestedExceptionUtils.getMostSpecificCause(ex) instanceof SQLException sql
                && CHECK_VIOLATION.equals(sql.getSQLState());
    }
}
