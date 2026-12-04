package br.com.pixkeys.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;

/**
 * Relógio injetável (os testes usam um relógio fixo para simular a validade das Idempotency-Keys)
 * e agendamento da limpeza das chaves vencidas.
 */
@Configuration
@EnableScheduling
public class TimeAndSchedulingConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
