package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.entities.*;
import br.com.ateliedigital.orders.enums.PaymentStatus;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class PaymentTest {
    final Instant now = Instant.parse("2026-11-26T12:00:00Z");
    Payment payment() {
        var amounts = CheckoutAmounts.calculate(List.of(new CheckoutAmounts.StoreAmount(UUID.randomUUID(),10000,1000)),80);
        return new Payment(new Checkout(UUID.randomUUID(),"key","hash",now,amounts),1,11000,80,now);
    }
    @Test void uncertainCreationCanBeRecoveredWithoutRegressingPayment() {
        var payment = payment();
        payment.creationUnknown(now.plusSeconds(60));
        assertEquals(PaymentStatus.CREATION_UNKNOWN, payment.status());
        payment.confirm(11000,80,now.plusSeconds(10));
        payment.recordCreated("pix_1",now.plusSeconds(900),"code");
        payment.expireConfirmed();
        assertEquals(PaymentStatus.PAID,payment.status());
    }
    @Test void validatesResponseAndDoesNotReplaceRemoteIdentity() {
        var payment = payment();
        assertThrows(IllegalArgumentException.class, () -> payment.recordCreated("", now, "code"));
        payment.recordCreated("pix_1",now.plusSeconds(900),"code");
        assertEquals(PaymentStatus.PENDING,payment.status());
        payment.recordCreated("pix_1",now.plusSeconds(900),"code");
        assertThrows(IllegalStateException.class, () -> payment.recordCreated("pix_2",now.plusSeconds(900),"code"));
        assertThrows(IllegalStateException.class,payment::failCreationDefinitively);
    }
    @Test void rejectsMismatchedAmountAndRecordsActualFeeDivergence() {
        var payment = payment();
        assertThrows(IllegalArgumentException.class, () -> payment.confirm(10999,80,now));
        assertEquals(PaymentStatus.CREATING,payment.status());
        payment.confirm(11000,100,now);
        assertTrue(payment.feeDivergence());
        payment.confirm(11000,100,now);
        assertThrows(IllegalStateException.class, () -> payment.confirm(11000,80,now));
    }
    @Test void expiryDoesNotDiscardLateFinancialEvidence() {
        var payment = payment();
        payment.recordCreated("pix_1",now.plusSeconds(900),"code");
        payment.expireConfirmed();
        assertEquals(PaymentStatus.EXPIRED,payment.status());
        payment.confirm(11000,80,now.plusSeconds(901));
        assertEquals(PaymentStatus.PAID,payment.status());
    }
    @Test void definitiveFailureCannotBeInferredFromUnknownCreation() {
        var payment = payment();
        payment.creationUnknown(now.plusSeconds(60));
        assertThrows(IllegalStateException.class,payment::failCreationDefinitively);
        var rejected = payment();
        rejected.failCreationDefinitively();
        assertEquals(PaymentStatus.FAILED,rejected.status());
    }
    @Test void definitiveCreationFailureCannotBecomePendingAfterDelayedResponse() {
        var payment = payment();
        payment.failCreationDefinitively();
        assertThrows(IllegalStateException.class,
                () -> payment.recordCreated("pix_late", now.plusSeconds(900), "code"));
        assertEquals(PaymentStatus.FAILED, payment.status());
        assertNull(payment.providerExternalId());
    }
    @Test void confirmedPaymentCanRetainUnknownProviderFeeWithoutInventingZero() {
        var payment = payment();
        payment.recordCreated("pix_1", now.plusSeconds(900), "code");
        payment.confirm(11000, (Long) null, now.plusSeconds(20));
        assertEquals(PaymentStatus.PAID, payment.status());
        assertNull(payment.actualFee());
    }
}
