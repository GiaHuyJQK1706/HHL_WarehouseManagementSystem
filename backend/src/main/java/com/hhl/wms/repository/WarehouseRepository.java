package com.hhl.wms.repository;

import com.hhl.wms.entity.Warehouse;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface WarehouseRepository extends JpaRepository<Warehouse, Long> {

    /** Q-LG-2: các kho user quản lý, sắp theo mã kho. */
    @Query(
            value =
                    """
                    SELECT w.* FROM warehouse w
                      JOIN user_warehouse uw ON uw.warehouse_id = w.id
                     WHERE uw.user_id = :userId
                     ORDER BY w.code
                    """,
            nativeQuery = true)
    List<Warehouse> findManagedBy(long userId);
}
