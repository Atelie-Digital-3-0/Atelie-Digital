package br.com.ateliedigital.accounts.service;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.springframework.scheduling.quartz.QuartzJobBean;

@DisallowConcurrentExecution
public class SubAccountReconciliationJob extends QuartzJobBean {
    private SubAccountReconciliationService reconciliation;
    public void setReconciliation(SubAccountReconciliationService reconciliation) { this.reconciliation = reconciliation; }
    @Override protected void executeInternal(JobExecutionContext context) throws JobExecutionException {
        if (reconciliation == null) throw new JobExecutionException("Subaccount reconciliation unavailable");
        reconciliation.reconcile(50);
    }
}
