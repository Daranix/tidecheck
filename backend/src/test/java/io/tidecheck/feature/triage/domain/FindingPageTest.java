package io.tidecheck.feature.triage.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.tidecheck.domain.Finding;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FindingPageTest {

    private static FindingView view(String vulnId) {
        return new FindingView(
                UUID.randomUUID(), UUID.randomUUID(), "trivy", vulnId, Finding.Severity.HIGH,
                "openssl", "3.0.1", null, "detail", List.of(), false, null, Instant.parse("2026-11-18T10:00:00Z"));
    }

    private static List<FindingView> views(int count) {
        List<FindingView> views = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            views.add(view("CVE-" + index));
        }
        return views;
    }

    @Test
    void firstPageReturnsTheHeadAndTheFullTotal() {
        FindingPage page = FindingPage.of(views(5), 0, 2);

        assertEquals(2, page.items().size());
        assertEquals("CVE-0", page.items().get(0).vulnId());
        assertEquals("CVE-1", page.items().get(1).vulnId());
        assertEquals(5, page.totalItems());
    }

    @Test
    void pagesAreDisjointAndKeepTheSameTotal() {
        List<FindingView> all = views(5);

        FindingPage first = FindingPage.of(all, 0, 2);
        FindingPage second = FindingPage.of(all, 2, 2);

        assertEquals("CVE-2", second.items().get(0).vulnId());
        assertEquals(5, second.totalItems());
        assertTrue(first.items().stream().noneMatch(second.items()::contains));
    }

    @Test
    void anOffsetBeyondTheResultSetReturnsNoItemsButKeepsTheTotal() {
        FindingPage page = FindingPage.of(views(3), 10, 2);

        assertTrue(page.items().isEmpty());
        assertEquals(3, page.totalItems());
    }

    @Test
    void negativeOffsetIsClampedAndLimitIsAtLeastOne() {
        FindingPage page = FindingPage.of(views(3), -5, 0);

        assertEquals(1, page.items().size());
        assertEquals("CVE-0", page.items().get(0).vulnId());
        assertEquals(3, page.totalItems());
    }

    @Test
    void aLimitLargerThanTheRemainingItemsReturnsTheTail() {
        FindingPage page = FindingPage.of(views(3), 1, 50);

        assertEquals(2, page.items().size());
        assertEquals("CVE-1", page.items().get(0).vulnId());
        assertEquals(3, page.totalItems());
    }
}
