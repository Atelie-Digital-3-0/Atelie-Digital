package br.com.ateliedigital.orders.integrations;

/** Deliberately excludes raw HTTP bodies, secrets and PIX codes from exception messages. */
public class PaymentGatewayException extends RuntimeException {
    public enum Outcome { REJECTED, UNKNOWN, UNAVAILABLE }
    private final Outcome outcome;
    public PaymentGatewayException(Outcome outcome) {
        super("Payment provider result: " + outcome);
        this.outcome = outcome;
    }
    public Outcome outcome() { return outcome; }
}
