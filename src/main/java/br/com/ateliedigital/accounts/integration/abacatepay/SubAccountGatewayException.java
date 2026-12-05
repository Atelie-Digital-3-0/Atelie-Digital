package br.com.ateliedigital.accounts.integration.abacatepay;

public class SubAccountGatewayException extends RuntimeException {
    public enum Outcome { REJECTED, UNKNOWN }

    private final Outcome outcome;

    public SubAccountGatewayException(Outcome outcome, String message, Throwable cause) {
        super(message, cause);
        this.outcome = outcome;
    }

    public Outcome outcome() { return outcome; }
}
