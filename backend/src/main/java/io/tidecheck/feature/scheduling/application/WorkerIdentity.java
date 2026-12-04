package io.tidecheck.feature.scheduling.application;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.tidecheck.datasource.DataSourceConfig;
import io.tidecheck.domain.ScanJob;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;

/**
 * Identity of the application node that owns a running scan and, in clustered mode,
 * the set of peers currently checking in through the shared Quartz tables.
 *
 * <p>This is what keeps startup recovery safe when several nodes share a database:
 * a node only fails the jobs it owned itself (a restart) plus jobs whose owner stopped
 * checking in.
 */
@ApplicationScoped
public class WorkerIdentity {

    private static final Logger LOG = Logger.getLogger(WorkerIdentity.class);
    private static final long MIN_CHECKIN_INTERVAL_MILLIS = 1_000L;

    private final Scheduler scheduler;
    private final DataSourceConfig dataSourceConfig;
    private final long checkinIntervalMillis;

    @Inject
    public WorkerIdentity(
            Scheduler scheduler,
            DataSourceConfig dataSourceConfig,
            @ConfigProperty(name = "quarkus.quartz.cluster-checkin-interval", defaultValue = "15000")
            long checkinIntervalMillis) {
        this.scheduler = scheduler;
        this.dataSourceConfig = dataSourceConfig;
        this.checkinIntervalMillis = checkinIntervalMillis;
    }

    /** Quartz instance id of this node, e.g. {@code host-1732100000000}. */
    public String current() {
        try {
            return scheduler.getSchedulerInstanceId();
        } catch (SchedulerException exception) {
            throw new IllegalStateException("Unable to resolve the Quartz scheduler instance id", exception);
        }
    }

    /**
     * Instance ids whose last cluster check-in is still fresh. Only a PostgreSQL datasource
     * runs a clustered Quartz store, so SQLite (one node, in-memory store) has no peers to
     * report and every job not owned by this node is considered abandoned.
     */
    public Set<String> live() {
        if (!"postgresql".equals(dataSourceConfig.kind())) {
            return Set.of();
        }
        long staleBefore = System.currentTimeMillis() - staleThresholdMillis();
        List<?> rows = QuarkusTransaction.requiringNew().call(() ->
                ScanJob.getEntityManager()
                        .createNativeQuery("select instance_name from qrtz_scheduler_state"
                                + " where last_checkin_time > ?1")
                        .setParameter(1, staleBefore)
                        .getResultList());
        Set<String> live = new HashSet<>();
        for (Object row : rows) {
            if (row instanceof String name && !name.isBlank()) {
                live.add(name);
            }
        }
        LOG.debugf("Fresh scheduler instances: %s", live);
        return live;
    }

    private long staleThresholdMillis() {
        return Math.max(checkinIntervalMillis, MIN_CHECKIN_INTERVAL_MILLIS) * 3;
    }
}
