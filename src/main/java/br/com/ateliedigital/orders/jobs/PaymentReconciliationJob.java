package br.com.ateliedigital.orders.jobs;

import br.com.ateliedigital.orders.services.PaymentReconciliationSweep;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.springframework.scheduling.quartz.QuartzJobBean;
import org.quartz.DisallowConcurrentExecution;

@DisallowConcurrentExecution
public class PaymentReconciliationJob extends QuartzJobBean {
    private PaymentReconciliationSweep sweep;
    public void setSweep(PaymentReconciliationSweep sweep) { this.sweep = sweep; }
    @Override protected void executeInternal(JobExecutionContext context) throws JobExecutionException {
        if (sweep == null) throw new JobExecutionException("Reconciliation sweep unavailable");
        sweep.runBatch(50);
    }
}
