package io.tidecheck.feature.scheduling.ports.out;

import org.quartz.Job;

/** Outbound port that supplies the Quartz job classes without exposing adapters to the application. */
public interface QuartzJobTypes {

    Class<? extends Job> scanExecution();

    Class<? extends Job> scheduleReconcile();

    Class<? extends Job> scheduledScan();
}
