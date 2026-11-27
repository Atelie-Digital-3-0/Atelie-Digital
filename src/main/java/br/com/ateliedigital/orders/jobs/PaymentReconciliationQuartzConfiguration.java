package br.com.ateliedigital.orders.jobs;

import br.com.ateliedigital.orders.repositories.PaymentRepository;
import br.com.ateliedigital.orders.services.PaymentReconciliationSweep;
import br.com.ateliedigital.orders.services.PaymentReconciliationSweepImpl;
import br.com.ateliedigital.orders.services.PaymentSettlementService;
import br.com.ateliedigital.orders.services.PaymentWebhookIngestion;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.time.Clock;

@Configuration
@ConditionalOnProperty(prefix = "atelie.orders", name = "enabled", havingValue = "true")
public class PaymentReconciliationQuartzConfiguration {
    @Bean PaymentReconciliationSweep ordersPaymentReconciliationSweep(PaymentRepository payments,
                                                                       PaymentSettlementService settlement,
                                                                       PaymentWebhookIngestion webhooks) {
        return new PaymentReconciliationSweepImpl(payments, settlement, webhooks, Clock.systemUTC());
    }

    @Bean JobDetail ordersPaymentReconciliationJobDetail(PaymentReconciliationSweep sweep) {
        var detail = JobBuilder.newJob(PaymentReconciliationJob.class)
                .withIdentity("orders-payment-reconciliation").storeDurably().build();
        // RAMJobStore only; database locks in settlement make overlapping instances safe.
        detail.getJobDataMap().put("sweep", sweep);
        return detail;
    }

    @Bean Trigger ordersPaymentReconciliationTrigger(JobDetail ordersPaymentReconciliationJobDetail) {
        return TriggerBuilder.newTrigger().forJob(ordersPaymentReconciliationJobDetail)
                .withIdentity("orders-payment-reconciliation-trigger")
                .withSchedule(SimpleScheduleBuilder.simpleSchedule().withIntervalInSeconds(60).repeatForever())
                .build();
    }
}
