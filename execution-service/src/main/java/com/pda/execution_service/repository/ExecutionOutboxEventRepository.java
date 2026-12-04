package com.pda.execution_service.repository;

import com.pda.execution_service.domain.ExecutionOutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ExecutionOutboxEventRepository extends JpaRepository<ExecutionOutboxEvent, Long> {
}
