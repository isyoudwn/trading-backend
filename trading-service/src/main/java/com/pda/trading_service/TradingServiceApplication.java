package com.pda.trading_service;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.mongodb.repository.config.EnableMongoRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(scanBasePackages = {
		"com.pda.trading_service",
		"com.pda.common_service"
})
@EnableJpaRepositories(basePackages = {
		"com.pda.trading_service.account.repository",
		"com.pda.trading_service.strategy.repository.jpa",
		"com.pda.trading_service.order.repository",
		"com.pda.trading_service.order.outbox",
		"com.pda.trading_service.order.messaging",
		"com.pda.trading_service.execution.repository",
		"com.pda.common_service.user.repository",
		"com.pda.common_service.stock.repository"
})
@EnableMongoRepositories(basePackages = {
		"com.pda.trading_service.strategy.repository.mongodb"
})
@EnableJpaAuditing
@EnableScheduling
public class TradingServiceApplication {

	public static void main(String[] args) {
		SpringApplication.run(TradingServiceApplication.class, args);
	}

}
