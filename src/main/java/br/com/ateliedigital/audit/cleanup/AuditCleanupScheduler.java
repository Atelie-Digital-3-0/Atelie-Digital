package br.com.ateliedigital.audit.cleanup;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Executa periodicamente a limpeza dos logs de auditoria já entregues. */
@Component
@ConditionalOnProperty(prefix = "atelie.audit.cleanup", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AuditCleanupScheduler {
    private static final Logger log = LoggerFactory.getLogger(AuditCleanupScheduler.class);

    private final AuditCleanupService cleanup;

    public AuditCleanupScheduler(AuditCleanupService cleanup) {
        this.cleanup = cleanup;
    }

    @Scheduled(fixedDelayString = "${atelie.audit.cleanup.interval-ms:60000}",
            initialDelayString = "${atelie.audit.cleanup.interval-ms:60000}")
    public void run() {
        int removed = cleanup.purgeDelivered();
        if (removed > 0) {
            log.info("Delivered audit logs removed. events={}", removed);
        }
    }
}
