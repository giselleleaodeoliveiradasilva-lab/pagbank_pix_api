package br.com.pixkeys.validation;

import java.util.Locale;

/**
 * Normalização única do valor de uma chave PIX, usada na validação, no cadastro e na busca.
 * Sem ela, "Ana@X.com" e "ana@x.com" virariam duas chaves diferentes, e a busca por uma não acharia a outra.
 *
 * <p>Por que minúsculas para todos os tipos, se só o e-mail precisa: a busca por valor não informa o tipo.
 * Isso é seguro porque CPF e telefone são só dígitos e '+', e o UUID da chave aleatória já é gerado em
 * minúsculas, então para esses tipos o lowercase não muda nada.
 */
public final class KeyNormalizer {

    private KeyNormalizer() {
    }

    /** Remove espaços nas pontas e converte para minúsculas. {@code null} continua {@code null}. */
    public static String normalize(String keyValue) {
        return keyValue == null ? null : keyValue.trim().toLowerCase(Locale.ROOT);
    }
}
