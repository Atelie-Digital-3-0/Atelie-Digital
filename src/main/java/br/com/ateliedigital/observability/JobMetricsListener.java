package br.com.ateliedigital.observability;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.listeners.JobListenerSupport;
import org.slf4j.MDC;

import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Metrica {@code atelie.job.execution} (Timer, labels {@code job} e {@code outcome}) para todos os jobs Quartz, sem
 * tocar nos jobs. {@code job} e um nome curto de conjunto fechado; job desconhecido vira a propria chave do Quartz
 * (definida no codigo, portanto tambem fechada).
 */
class JobMetricsListener extends JobListenerSupport {
    static final String METRIC = "atelie.job.execution";
    private static final String START_KEY = JobMetricsListener.class.getName() + ".start";
    private static final Map<String, String> JOB_NAMES = Map.of(
            "orders-payment-reconciliation", "payment_reconciliation",
            "accounts-subaccount-reconciliation", "subaccount_reconciliation",
            "accounts-withdrawal-event-recovery", "withdrawal_event_recovery");

    private final MeterRegistry meterRegistry;

    JobMetricsListener(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    @Override
    public String getName() {
        return "atelie-job-metrics";
    }

    @Override
    public void jobToBeExecuted(JobExecutionContext context) {
        context.put(START_KEY, System.nanoTime());
        MDC.put("job_name", jobName(context));
    }

    @Override
    public void jobWasExecuted(JobExecutionContext context, JobExecutionException exception) {
        try {
            if (context.get(START_KEY) instanceof Long start) {
                Timer.builder(METRIC)
                        .description("Execucoes dos jobs Quartz")
                        .tag("job", jobName(context))
                        .tag("outcome", exception == null ? "success" : "error")
                        .register(meterRegistry)
                        .record(System.nanoTime() - start, TimeUnit.NANOSECONDS);
            }
        } finally {
            MDC.remove("job_name");
        }
    }

    static String jobName(JobExecutionContext context) {
        String key = context.getJobDetail().getKey().getName();
        return JOB_NAMES.getOrDefault(key, key);
    }
}
