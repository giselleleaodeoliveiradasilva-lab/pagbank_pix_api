package br.com.pixkeys.enums;

/**
 * Tipos de chave PIX suportados.
 */
public enum PixKeyType {

    CPF(true),
    EMAIL(true),
    PHONE(true),
    RANDOM(false);

    private final boolean valueProvidedByClient;

    PixKeyType(boolean valueProvidedByClient) {
        this.valueProvidedByClient = valueProvidedByClient;
    }

    /**
     * Indica se o valor da chave é informado pelo cliente.
     * Para RANDOM, o valor é gerado pelo servidor.
     */
    public boolean isValueProvidedByClient() {
        return valueProvidedByClient;
    }
}