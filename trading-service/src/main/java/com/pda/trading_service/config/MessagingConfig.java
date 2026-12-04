package com.pda.trading_service.config;

import com.pda.common_service.outbox.OutboxAfterCommitPublisher;
import com.pda.common_service.outbox.OutboxKafkaPublisher;
import com.pda.common_service.outbox.OutboxRelay;
import com.pda.common_service.outbox.OutboxStore;
import com.pda.trading_service.order.outbox.OrderOutboxEvent;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
public class MessagingConfig {

    @Bean
    public Clock clock() {
        return Clock.system(ZoneId.of("Asia/Seoul"));
    }

    @Bean
    public OutboxStore orderOutboxStore(JdbcTemplate jdbcTemplate, TransactionTemplate transactionTemplate, Clock clock) {
        return new OutboxStore(jdbcTemplate, transactionTemplate, clock, OrderOutboxEvent.TABLE);
    }

    @Bean
    public OutboxKafkaPublisher orderOutboxPublisher(KafkaTemplate<String, String> kafkaTemplate,
                                                         OutboxStore orderOutboxStore) {
        return new OutboxKafkaPublisher(kafkaTemplate, orderOutboxStore);
    }

    @Bean
    public OutboxAfterCommitPublisher orderOutboxAfterCommitPublisher(OutboxKafkaPublisher orderOutboxPublisher) {
        return new OutboxAfterCommitPublisher(orderOutboxPublisher);
    }

    @Bean
    public OutboxRelay orderOutboxRelay(OutboxStore orderOutboxStore, OutboxKafkaPublisher orderOutboxPublisher,
                                            Clock clock,
                                            @Value("${outbox.confirm-timeout:10s}") Duration confirmTimeout,
                                            @Value("${outbox.batch-size:100}") int batchSize) {
        return new OutboxRelay(orderOutboxStore, orderOutboxPublisher, clock, confirmTimeout, batchSize);
    }

    /** 처리 실패한 메시지는 1초 간격 3번 재시도 후 {topic}-dlt로 보낸다. */
    @Bean
    public CommonErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafkaTemplate) {
        return new DefaultErrorHandler(new DeadLetterPublishingRecoverer(kafkaTemplate), new FixedBackOff(1000L, 3));
    }
}
