package com.hhl.wms.repository;

import com.hhl.wms.entity.User;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, Long> {

    /** Q-LG-1. Username so khớp chính xác (phân biệt hoa/thường) như unique constraint. */
    Optional<User> findByUsername(String username);
}
