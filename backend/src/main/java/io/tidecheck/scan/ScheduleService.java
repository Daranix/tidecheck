package io.tidecheck.scan;

import com.cronutils.model.Cron;
import com.cronutils.model.CronType;
import com.cronutils.model.definition.CronDefinitionBuilder;
import com.cronutils.model.time.ExecutionTime;
import com.cronutils.parser.CronParser;
import io.tidecheck.domain.Schedule;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

@ApplicationScoped
public class ScheduleService {

    private static final CronParser PARSER =
            new CronParser(CronDefinitionBuilder.instanceDefinitionFor(CronType.UNIX));

    public record CreateSchedule(
            String name, Long imageId, String cron, List<String> scanners, Boolean enabled) {
    }

    public record ScheduleView(
            Long id,
            String name,
            Long imageId,
            String cron,
            List<String> scanners,
            boolean enabled,
            Instant nextRunAt,
            Instant lastRunAt) {
    }

    public List<ScheduleView> list() {
        List<Schedule> schedules = Schedule.listAll();
        return schedules.stream().map(this::toView).toList();
    }

    @Transactional
    public ScheduleView create(CreateSchedule request) {
        Cron cron = validate(request.cron());
        if (request.scanners() == null || request.scanners().isEmpty()) {
            throw new IllegalArgumentException("At least one scanner is required");
        }
        Schedule schedule = new Schedule();
        schedule.name = request.name();
        schedule.imageId = request.imageId();
        schedule.cron = request.cron();
        schedule.scanners = request.scanners().toArray(String[]::new);
        schedule.enabled = !Boolean.FALSE.equals(request.enabled());
        schedule.nextRunAt = nextRun(cron);
        schedule.persist();
        return toView(schedule);
    }

    @Transactional
    public boolean delete(Long id) {
        return Schedule.deleteById(id);
    }

    @Transactional
    public Optional<ScheduleView> update(Long id, CreateSchedule request) {
        Schedule schedule = Schedule.findById(id);
        if (schedule == null) {
            return Optional.empty();
        }
        Cron cron = validate(request.cron());
        if (request.scanners() == null || request.scanners().isEmpty()) {
            throw new IllegalArgumentException("At least one scanner is required");
        }
        schedule.imageId = request.imageId();
        schedule.cron = request.cron();
        schedule.scanners = request.scanners().toArray(String[]::new);
        schedule.enabled = !Boolean.FALSE.equals(request.enabled());
        schedule.nextRunAt = nextRun(cron);
        schedule.updatedAt = Instant.now();
        return Optional.of(toView(schedule));
    }

    public static Cron validate(String expression) {
        if (expression == null || expression.isBlank()) {
            throw new IllegalArgumentException("Cron expression is required");
        }
        try {
            Cron cron = PARSER.parse(expression.trim());
            cron.validate();
            return cron;
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Malformed cron expression: " + expression, exception);
        }
    }

    public static Instant nextRun(Cron cron) {
        return ExecutionTime.forCron(cron)
                .nextExecution(java.time.ZonedDateTime.now(ZoneOffset.UTC))
                .map(value -> value.toInstant())
                .orElseThrow(() -> new IllegalStateException("No future cron execution found"));
    }

    public Optional<Schedule> find(Long id) {
        Schedule schedule = Schedule.findById(id);
        return Optional.ofNullable(schedule);
    }

    private ScheduleView toView(Schedule schedule) {
        return new ScheduleView(
                schedule.id,
                schedule.name,
                schedule.imageId,
                schedule.cron,
                List.of(schedule.scanners),
                schedule.enabled,
                schedule.nextRunAt,
                schedule.lastRunAt);
    }
}
