package br.com.ateliedigital.accounts;

import br.com.ateliedigital.accounts.service.WithdrawalWebhookIngestionImpl;
import br.com.ateliedigital.accounts.model.Withdrawal;
import br.com.ateliedigital.accounts.repository.WithdrawalRepository;
import br.com.ateliedigital.accounts.repository.WithdrawalEventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WithdrawalWebhookTest {
    @Test void signedTransferCompletesWithdrawalAndDuplicateDoesNothing() throws Exception {
        var withdrawals = mock(WithdrawalRepository.class);
        var events = mock(WithdrawalEventRepository.class);
        var tx = mock(TransactionTemplate.class);
        doAnswer(call -> { ((java.util.function.Consumer<TransactionStatus>) call.getArgument(0))
                .accept(mock(TransactionStatus.class)); return null; }).when(tx).executeWithoutResult(any());
        var local = new Withdrawal(UUID.randomUUID(), "wd-123", 7000, Instant.now());
        when(withdrawals.findByExternalId("wd-123")).thenReturn(Optional.of(local));
        when(withdrawals.lockByExternalId("wd-123")).thenReturn(Optional.of(local));
        var stored = new java.util.concurrent.atomic.AtomicReference<br.com.ateliedigital.accounts.model.WithdrawalEvent>();
        when(events.findByEventId("log_123")).thenAnswer(call -> Optional.ofNullable(stored.get()));
        when(events.saveAndFlush(any())).thenAnswer(call -> { stored.set(call.getArgument(0)); return stored.get(); });
        var service = new WithdrawalWebhookIngestionImpl(withdrawals, events, tx, new ObjectMapper(),
                "0123456789abcdef0123456789abcdef", "signature-key", false,
                mock(br.com.ateliedigital.accounts.audit.WithdrawalAuditTrail.class));
        byte[] body = """
                {"id":"log_123","event":"transfer.completed","apiVersion":2,"devMode":false,
                 "data":{"transfer":{"id":"tran_123","externalId":"wd-123","amount":7000,
                 "status":"COMPLETE","method":"PIX","platformFee":80}}}
                """.getBytes(StandardCharsets.UTF_8);
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("signature-key".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        var signature = Base64.getEncoder().encodeToString(mac.doFinal(body));
        service.receive(body, "0123456789abcdef0123456789abcdef", signature);
        service.receive(body, "0123456789abcdef0123456789abcdef", signature);
        assertEquals(Withdrawal.Status.COMPLETED, local.status());
        assertEquals(6920, local.netAmount());
        verify(events, times(1)).saveAndFlush(any());
        assertThrows(SecurityException.class, () -> service.receive(body, "bad", signature));
    }
}
