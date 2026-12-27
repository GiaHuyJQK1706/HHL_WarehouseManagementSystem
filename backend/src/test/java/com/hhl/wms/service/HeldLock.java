package com.hhl.wms.service;

import java.sql.Connection;
import java.sql.SQLException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/**
 * Giữ khóa trong 1 transaction riêng cho đến khi {@link #close()}, để test dừng được code đang chạy
 * đúng ở câu SQL cần khóa đó. Đóng thì rollback, không để lại dữ liệu.
 */
class HeldLock implements AutoCloseable {

    private final Connection connection;

    private HeldLock(Connection connection) {
        this.connection = connection;
    }

    /** Chạy câu {@code SELECT ... FOR ...} trên connection riêng và giữ khóa lấy được. */
    static HeldLock acquire(JdbcTemplate jdbc, String lockSql, Object... args) throws SQLException {
        Connection connection = jdbc.getDataSource().getConnection();
        connection.setAutoCommit(false);
        new JdbcTemplate(new SingleConnectionDataSource(connection, true))
                .queryForList(lockSql, args);
        return new HeldLock(connection);
    }

    static HeldLock warehouse(JdbcTemplate jdbc, String code) throws SQLException {
        return acquire(jdbc, "SELECT 1 FROM warehouse WHERE code = ? FOR NO KEY UPDATE", code);
    }

    @Override
    public void close() throws SQLException {
        connection.rollback();
        connection.setAutoCommit(true);
        connection.close();
    }
}
