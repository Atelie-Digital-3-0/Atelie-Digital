package br.com.ateliedigital.accounts;

import br.com.ateliedigital.accounts.model.Withdrawal;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class WithdrawalTest {
    @Test void recordsProviderFeeWithoutChargingItTwice() {
        var withdrawal = new Withdrawal(UUID.randomUUID(), "wd-123", 7000, Instant.now());
        withdrawal.apply("tran_123", 80, "COMPLETE");
        assertEquals(7000, withdrawal.amount());
        assertEquals(80, withdrawal.fee());
        assertEquals(6920, withdrawal.netAmount());
        assertEquals(Withdrawal.Status.COMPLETED, withdrawal.status());
        withdrawal.apply("tran_123", 80, "COMPLETE");
        assertThrows(IllegalStateException.class, () -> withdrawal.apply("tran_other", 80, "COMPLETE"));
    }

    @Test void ambiguousResultKeepsFundsReservedLocally() {
        var withdrawal = new Withdrawal(UUID.randomUUID(), "wd-123", 7000, Instant.now());
        withdrawal.markUnknown();
        assertEquals(Withdrawal.Status.UNKNOWN, withdrawal.status());
        assertTrue(withdrawal.reservesBalance());
    }
}
