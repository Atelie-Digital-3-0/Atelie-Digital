package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.entities.Checkout;
import br.com.ateliedigital.orders.enums.CheckoutStatus;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class CheckoutTest {
    private final Instant now = Instant.parse("2026-11-26T12:00:00Z");
    private Checkout checkout() { return new Checkout(UUID.randomUUID(), "key", "hash", now); }

    @Test void paymentWinsOverCancellationRequestAndDelayedCreationResponse() {
        var checkout = checkout();
        checkout.requestCancellation(now);
        assertEquals(CheckoutStatus.CANCEL_REQUESTED, checkout.status());
        checkout.paymentCreated();
        assertEquals(CheckoutStatus.CANCEL_REQUESTED, checkout.status());
        checkout.confirmPayment(now.plusSeconds(30));
        checkout.paymentCreated();
        checkout.confirmPayment(now.plusSeconds(40));
        checkout.cancelDefinitively();
        assertEquals(CheckoutStatus.PAID, checkout.status());
        assertEquals(now.plusSeconds(30), checkout.paidAt());
    }
    @Test void pendingCancellationIsIdempotentAndDoesNotCancelImmediately() {
        var checkout = checkout();
        checkout.paymentCreated();
        assertEquals(CheckoutStatus.PENDING_PAYMENT, checkout.status());
        checkout.requestCancellation(now);
        checkout.requestCancellation(now.plusSeconds(1));
        assertEquals(CheckoutStatus.CANCEL_REQUESTED, checkout.status());
        checkout.cancelDefinitively();
        checkout.cancelDefinitively();
        checkout.paymentCreated();
        assertEquals(CheckoutStatus.CANCELLED, checkout.status());
    }
    @Test void latePaymentRecordsFinancialFactWithoutReopeningCancelledCheckout() {
        var checkout = checkout();
        checkout.cancelDefinitively();
        checkout.confirmPayment(now);
        checkout.confirmPayment(now.plusSeconds(1));
        assertEquals(CheckoutStatus.CANCELLED, checkout.status());
        assertTrue(checkout.reconciliationRequired());
        assertEquals(now, checkout.paidAt());
    }
    @Test void cannotRequestCancellationAfterPayment() {
        var checkout = checkout();
        checkout.confirmPayment(now);
        assertThrows(IllegalStateException.class, () -> checkout.requestCancellation(now));
        assertEquals(CheckoutStatus.PAID, checkout.status());
    }
    @Test void rejectsMissingIdentityAndInvalidTimestampsBeforeMutation() {
        assertThrows(IllegalArgumentException.class, () -> new Checkout(null, "key", "hash", now));
        assertThrows(IllegalArgumentException.class, () -> new Checkout(UUID.randomUUID(), " ", "hash", now));
        var checkout = checkout();
        assertThrows(IllegalArgumentException.class, () -> checkout.confirmPayment(now.minusSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> checkout.requestCancellation(null));
        assertEquals(CheckoutStatus.CREATING, checkout.status());
    }
}
