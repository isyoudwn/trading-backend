package com.pda.trading_service.order.event;

import com.pda.trading_service.order.service.dto.OrderEventDto;
import lombok.Getter;
import org.springframework.context.ApplicationEvent;

@Getter
public class OrderCreatedEvent extends ApplicationEvent {

    private final OrderEventDto orderDto;

    public OrderCreatedEvent(Object source, OrderEventDto orderDto) {
        super(source);
        this.orderDto = orderDto;
    }
}