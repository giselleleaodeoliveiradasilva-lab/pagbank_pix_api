package br.com.pixkeys.security;

import java.util.List;

/** Escopos aceitos nos tokens (claim {@code scope}). */
public final class Scopes {

    public static final String PIX_KEYS_READ = "pix-keys:read";
    public static final String PIX_KEYS_WRITE = "pix-keys:write";
    public static final String METRICS_READ = "metrics:read";
    /** Separado do read: a trilha identifica quem operou cada chave, o que nem todo leitor precisa ver. */
    public static final String PIX_KEYS_AUDIT = "pix-keys:audit";

    public static final List<String> ALL = List.of(PIX_KEYS_READ, PIX_KEYS_WRITE, METRICS_READ, PIX_KEYS_AUDIT);

    private Scopes() {
    }

    /** Autoridade que o Spring Security cria para um escopo do token. */
    public static String authority(String scope) {
        return "SCOPE_" + scope;
    }
}
