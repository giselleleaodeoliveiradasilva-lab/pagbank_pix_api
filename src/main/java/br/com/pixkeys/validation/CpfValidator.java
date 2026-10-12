package br.com.pixkeys.validation;

/**
 * Validação de CPF (11 dígitos numéricos com dígitos verificadores).
 * Classe utilitária pura, sem dependência de framework: fácil de testar.
 */
public final class CpfValidator {

    private static final int CPF_LENGTH = 11;
    private static final int FIRST_CHECK_DIGIT_BASE = 9;
    private static final int SECOND_CHECK_DIGIT_BASE = 10;

    private CpfValidator() {
    }

    public static boolean isValid(String cpf) {
        if (cpf == null || !cpf.matches("\\d{" + CPF_LENGTH + "}")) {
            return false;
        }
        if (hasAllDigitsEqual(cpf)) {
            return false;
        }
        return checkDigit(cpf, FIRST_CHECK_DIGIT_BASE) == digitAt(cpf, FIRST_CHECK_DIGIT_BASE)
                && checkDigit(cpf, SECOND_CHECK_DIGIT_BASE) == digitAt(cpf, SECOND_CHECK_DIGIT_BASE);
    }

    private static boolean hasAllDigitsEqual(String cpf) {
        return cpf.chars().distinct().count() == 1;
    }

    private static int checkDigit(String cpf, int baseLength) {
        int sum = 0;
        for (int i = 0; i < baseLength; i++) {
            sum += digitAt(cpf, i) * (baseLength + 1 - i);
        }
        int remainder = (sum * 10) % 11;
        return remainder == 10 ? 0 : remainder;
    }

    private static int digitAt(String cpf, int index) {
        return Character.getNumericValue(cpf.charAt(index));
    }
}
