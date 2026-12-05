package com.pda.execution_service;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 체결계(가상). 주문 접수 이벤트를 받아 최신 시세로 체결하고, 체결 내역을 저장한 뒤 체결 이벤트를 발행한다. 증권사에는 주문하지 않는다.
 */
@SpringBootApplication(scanBasePackages = {
		"com.pda.execution_service",
		"com.pda.common_service"
})
@EnableJpaRepositories(basePackages = {
		"com.pda.execution_service.repository",
		"com.pda.common_service.user.repository",
		"com.pda.common_service.stock.repository"
})
@EnableJpaAuditing
@EnableScheduling
public class ExecutionServiceApplication {

	public static void main(String[] args) {
		SpringApplication.run(ExecutionServiceApplication.class, args);
	}

}
