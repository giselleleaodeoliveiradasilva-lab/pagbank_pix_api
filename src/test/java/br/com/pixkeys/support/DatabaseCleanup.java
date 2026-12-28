package br.com.pixkeys.support;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Limpa as tabelas entre os testes que commitam de verdade (MockMvc). Por JDBC porque a trilha de auditoria é
 * append-only e o repositório dela não tem delete; a ordem segue as FKs (auditoria e idempotência antes das chaves).
 */
public final class DatabaseCleanup {

    private DatabaseCleanup() {
    }

    public static void deleteAll(JdbcTemplate jdbc) {
        jdbc.update("DELETE FROM pix_key_audit_events");
        jdbc.update("DELETE FROM idempotency_keys");
        jdbc.update("DELETE FROM pix_keys");
    }
}
