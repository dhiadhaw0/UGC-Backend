package com.yougc.repository;

import com.yougc.entity.LoginEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface LoginEventRepository extends JpaRepository<LoginEvent, UUID> {

    long countByEmailAndSuccess(String email, boolean success);
}
