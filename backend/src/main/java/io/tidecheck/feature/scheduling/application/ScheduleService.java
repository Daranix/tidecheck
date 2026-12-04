package io.tidecheck.feature.scheduling.application;

import io.tidecheck.feature.scheduling.domain.ScheduleChanged;
import io.tidecheck.feature.scanning.application.ScanJobService;
import io.tidecheck.feature.scanning.ports.out.Scanner;
import com.cronutils.model.Cron;
import com.cronutils.model.CronType;
import com.cronutils.model.definition.CronDefinitionBuilder;
import com.cronutils.model.time.ExecutionTime;
import com.cronutils.parser.CronParser;
import io.quarkus.hibernate.orm.panache.PanacheQuery;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;
import io.tidecheck.api.PageView;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.Schedule;
import io.tidecheck.mapper.EntityMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Event;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = @Inject)
public class ScheduleService {

    private final EntityMapper mapper;
    private final Event<ScheduleChanged> scheduleChanged;

    private static final CronParser PARSER =
            new CronParser(CronDefinitionBuilder.instanceDefinitionFor(CronType.UNIX));

    public record CreateSchedule(
            @NotBlank(message = "Schedule name is required") @Size(max = 120) String name,
            @Positive(message = "Image ID must be positive") Long imageId,
            @NotBlank(message = "Cron expression is required") @Size(max = 100) String cron,
            @NotEmpty(message = "At least one scanner is required") List<@NotBlank String> scanners,
            Boolean enabled) {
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

    private static Sort resolveSort(String sortBy, String sortDir) {
        String field = switch (sortBy == null ? "" : sortBy.trim()) {
            case "name" -> "name";
            case "image" -> "imageId";
            case "cron" -> "cron";
            case "enabled" -> "enabled";
            case "nextRun" -> "nextRunAt";
            case "lastRun" -> "lastRunAt";
            default -> "id";
        };
        Sort.Direction direction = "asc".equalsIgnoreCase(sortDir)
                ? Sort.Direction.Ascending
                : Sort.Direction.Descending;
        return Sort.by(field, direction);
    }

    public List<ScheduleView> list() {
        return list(null, null);
    }

    public List<ScheduleView> list(String sortBy, String sortDir) {
        List<Schedule> schedules = Schedule.findAll(resolveSort(sortBy, sortDir)).list();
        return schedules.stream().map(mapper::toScheduleView).toList();
    }

    public PageView<ScheduleView> listPage(
            String sortBy, String sortDir, Integer page, Integer size) {
        int resolvedPage = PageView.normalizePage(page);
        int resolvedSize = PageView.normalizeSize(size);
        PanacheQuery<Schedule> query = Schedule.findAll(resolveSort(sortBy, sortDir));
        long totalItems = query.count();
        int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / resolvedSize));
        int effectivePage = Math.min(resolvedPage, totalPages);
        List<ScheduleView> items = query.page(Page.of(effectivePage - 1, resolvedSize))
                .list()
                .stream()
                .map(mapper::toScheduleView)
                .toList();
        return PageView.of(items, totalItems, effectivePage, resolvedSize);
    }

    @Transactional
    public ScheduleView create(CreateSchedule request) {
        if (request == null || request.name() == null || request.name().isBlank()) {
            throw new IllegalArgumentException("Schedule name is required");
        }
        String name = request.name().trim();
        if (Schedule.count("name", name) > 0) {
            throw new IllegalArgumentException("Schedule name already exists: " + name);
        }
        validateImageExists(request.imageId());
        Cron cron = validate(request.cron());
        List<String> scanners = ScanJobService.normalizeScanners(request.scanners());
        Schedule schedule = new Schedule();
        schedule.name = name;
        schedule.imageId = request.imageId();
        schedule.cron = request.cron().trim();
        schedule.scanners = scanners.toArray(String[]::new);
        schedule.enabled = !Boolean.FALSE.equals(request.enabled());
        schedule.nextRunAt = nextRun(cron);
        schedule.persist();
        scheduleChanged.fire(new ScheduleChanged(schedule.id, false));
        return mapper.toScheduleView(schedule);
    }

    @Transactional
    public boolean delete(Long id) {
        boolean deleted = Schedule.deleteById(id);
        if (deleted) {
            scheduleChanged.fire(new ScheduleChanged(id, true));
        }
        return deleted;
    }

    @Transactional
    public Optional<ScheduleView> update(Long id, CreateSchedule request) {
        if (request == null) {
            throw new IllegalArgumentException("Schedule payload is required");
        }
        Schedule schedule = Schedule.findById(id);
        if (schedule == null) {
            return Optional.empty();
        }
        validateImageExists(request.imageId());
        Cron cron = validate(request.cron());
        List<String> scanners = ScanJobService.normalizeScanners(request.scanners());
        schedule.imageId = request.imageId();
        schedule.cron = request.cron().trim();
        schedule.scanners = scanners.toArray(String[]::new);
        schedule.enabled = !Boolean.FALSE.equals(request.enabled());
        schedule.nextRunAt = nextRun(cron);
        schedule.updatedAt = Instant.now();
        scheduleChanged.fire(new ScheduleChanged(schedule.id, false));
        return Optional.of(mapper.toScheduleView(schedule));
    }

    private static void validateImageExists(Long imageId) {
        if (imageId == null) {
            return;
        }
        if (imageId <= 0 || Image.findById(imageId) == null) {
            throw new IllegalArgumentException("Image not found: " + imageId);
        }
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
        return nextRun(cron, Instant.now());
    }

    /** Next execution strictly after {@code from}, evaluated in UTC to match the Quartz trigger. */
    public static Instant nextRun(Cron cron, Instant from) {
        return ExecutionTime.forCron(cron)
                .nextExecution(ZonedDateTime.ofInstant(from, ZoneOffset.UTC))
                .map(value -> value.toInstant())
                .orElseThrow(() -> new IllegalStateException("No future cron execution found"));
    }

    public Optional<Schedule> find(Long id) {
        Schedule schedule = Schedule.findById(id);
        return Optional.ofNullable(schedule);
    }
}
