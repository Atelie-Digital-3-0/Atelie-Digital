package br.com.ateliedigital.accounts.service;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.springframework.scheduling.quartz.QuartzJobBean;

@DisallowConcurrentExecution
public class WithdrawalEventReconciliationJob extends QuartzJobBean {
    private WithdrawalWebhookIngestion ingestion;
    public void setIngestion(WithdrawalWebhookIngestion ingestion) { this.ingestion = ingestion; }
    @Override protected void executeInternal(JobExecutionContext context) throws JobExecutionException {
        if (ingestion == null) throw new JobExecutionException("Withdrawal event recovery unavailable");
        ingestion.recoverPending(50);
    }
}
