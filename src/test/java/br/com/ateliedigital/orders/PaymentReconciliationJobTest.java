package br.com.ateliedigital.orders;

import br.com.ateliedigital.orders.jobs.PaymentReconciliationJob;
import br.com.ateliedigital.orders.services.PaymentReconciliationSweep;
import org.junit.jupiter.api.Test;
import org.quartz.JobExecutionContext;
import org.quartz.Scheduler;
import org.quartz.SchedulerContext;
import org.quartz.JobDataMap;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class PaymentReconciliationJobTest {
    @Test void quartzRunExecutesOneBoundedReconciliationBatch() throws Exception {
        var sweep = mock(PaymentReconciliationSweep.class);
        var job = new PaymentReconciliationJob();
        job.setSweep(sweep);
        var context = mock(JobExecutionContext.class);
        var scheduler = mock(Scheduler.class);
        when(context.getScheduler()).thenReturn(scheduler);
        when(scheduler.getContext()).thenReturn(new SchedulerContext());
        when(context.getMergedJobDataMap()).thenReturn(new JobDataMap());
        job.execute(context);
        verify(sweep).runBatch(50);
    }

    @Test void missingSweepFailsTheQuartzRunInsteadOfSkippingSilently() throws Exception {
        var job = new PaymentReconciliationJob();
        var context = mock(JobExecutionContext.class);
        var scheduler = mock(Scheduler.class);
        when(context.getScheduler()).thenReturn(scheduler);
        when(scheduler.getContext()).thenReturn(new SchedulerContext());
        when(context.getMergedJobDataMap()).thenReturn(new JobDataMap());
        assertThatThrownBy(() -> job.execute(context))
                .isInstanceOf(org.quartz.JobExecutionException.class)
                .hasMessage("Reconciliation sweep unavailable");
    }
}
