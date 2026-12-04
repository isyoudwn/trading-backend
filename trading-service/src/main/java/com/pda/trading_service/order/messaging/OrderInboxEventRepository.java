package com.pda.trading_service.order.messaging;

import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderInboxEventRepository extends JpaRepository<OrderInboxEvent, String> {
}
