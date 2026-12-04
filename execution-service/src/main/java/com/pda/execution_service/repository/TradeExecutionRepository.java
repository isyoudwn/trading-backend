package com.pda.execution_service.repository;

import com.pda.execution_service.domain.TradeExecution;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TradeExecutionRepository extends JpaRepository<TradeExecution, Long> {

    boolean existsByStockOrderId(Long stockOrderId);
}
