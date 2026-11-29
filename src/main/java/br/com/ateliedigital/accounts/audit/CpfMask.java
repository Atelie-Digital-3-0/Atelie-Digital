package br.com.ateliedigital.accounts.audit;

/** Máscara do CPF nos logs de auditoria: mantém só os seis dígitos centrais ({@code ***.456.789-**}). */
final class CpfMask {
    private CpfMask() { }

    static String mask(String cpf) {
        if (cpf == null) {
            return null;
        }
        if (!cpf.matches("\\d{11}")) {
            return "***.***.***-**";
        }
        return "***." + cpf.substring(3, 6) + "." + cpf.substring(6, 9) + "-**";
    }
}
