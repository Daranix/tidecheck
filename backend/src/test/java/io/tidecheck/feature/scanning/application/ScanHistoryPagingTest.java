package io.tidecheck.feature.scanning.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.tidecheck.api.PageView;
import io.tidecheck.domain.Image;
import io.tidecheck.domain.ScanJob;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Proves the scan history pages on the server: the total is a COUNT over the whole
 * image history, not the size of the fetched slice, so page 2 still has rows.
 */
@QuarkusTest
@Tag("integration")
@TestProfile(ScanHistoryPagingTest.SqliteProfile.class)
class ScanHistoryPagingTest {

    public static final class SqliteProfile implements QuarkusTestProfile {
        @Override
        public String getConfigProfile() {
            return "sqlite";
        }
    }

    @Inject
    ScanJobService jobs;

    @Test
    void secondPageContainsRowsAndTotalComesFromTheDatabase() {
        Fixture fixture = persistJobs(3);
        try {
            PageView<ScanJob> first = jobs.historyPage(fixture.imageId(), 1, 2, "id", "desc");

            assertEquals(3, first.totalItems());
            assertEquals(2, first.totalPages());
            assertEquals(2, first.items().size());
            assertEquals(1, first.page());
            assertEquals(2, first.size());

            PageView<ScanJob> second = jobs.historyPage(fixture.imageId(), 2, 2, "id", "desc");

            assertEquals(3, second.totalItems());
            assertEquals(2, second.totalPages());
            assertEquals(2, second.page());
            assertEquals(1, second.items().size());
            assertNotEquals(first.items().getFirst().id, second.items().getFirst().id);
            assertNotEquals(first.items().get(1).id, second.items().getFirst().id);
        } finally {
            deleteFixture(fixture);
        }
    }

    @Test
    void pageBeyondTheLastClampsAndDefaultSizeIsTheHistoryDefault() {
        Fixture fixture = persistJobs(3);
        try {
            PageView<ScanJob> beyond = jobs.historyPage(fixture.imageId(), 99, 2, "id", "desc");

            assertEquals(2, beyond.page());
            assertEquals(1, beyond.items().size());

            PageView<ScanJob> defaulted = jobs.historyPage(fixture.imageId(), null, null, "id", "desc");
            assertEquals(ScanJobService.DEFAULT_HISTORY_LIMIT, defaulted.size());
            assertEquals(3, defaulted.totalItems());
        } finally {
            deleteFixture(fixture);
        }
    }

    @Test
    void sizeKeepsTheExistingHistoryBounds() {
        Fixture fixture = persistJobs(3);
        try {
            assertEquals(ScanJobService.MAX_HISTORY_LIMIT,
                    jobs.historyPage(fixture.imageId(), 1, 10_000, "id", "desc").size());
            assertEquals(1, jobs.historyPage(fixture.imageId(), 1, 0, "id", "desc").size());
        } finally {
            deleteFixture(fixture);
        }
    }

    @Test
    void existingLimitBasedHistoryStillReturnsTheNewestSlice() {
        Fixture fixture = persistJobs(3);
        try {
            List<ScanJob> recent = jobs.history(fixture.imageId(), 2, "id", "desc");

            assertEquals(2, recent.size());
            assertEquals(3, jobs.countHistory(fixture.imageId()));
            assertEquals(fixture.jobIds().get(2), recent.getFirst().id);
        } finally {
            deleteFixture(fixture);
        }
    }

    private record Fixture(UUID imageId, List<UUID> jobIds) {
    }

    private Fixture persistJobs(int count) {
        return QuarkusTransaction.requiringNew().call(() -> {
            Image image = new Image();
            image.reference = "integration/history-paging:" + UUID.randomUUID();
            image.architecture = "amd64";
            image.persist();

            List<UUID> jobIds = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                ScanJob job = new ScanJob();
                job.imageId = image.id;
                job.status = ScanJob.Status.COMPLETED;
                job.scanners = new String[] {"trivy"};
                job.triggeredBy = "user";
                job.persist();
                jobIds.add(job.id);
            }
            return new Fixture(image.id, jobIds);
        });
    }

    private void deleteFixture(Fixture fixture) {
        QuarkusTransaction.requiringNew().run(() -> {
            ScanJob.delete("imageId", fixture.imageId());
            Image.deleteById(fixture.imageId());
        });
    }
}
