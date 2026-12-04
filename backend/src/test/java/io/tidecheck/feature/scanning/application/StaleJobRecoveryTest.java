package io.tidecheck.feature.scanning.application;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Multi-node recovery rule: a node only fails jobs it owned itself (restart) or jobs whose
 * owner stopped checking in. A live peer's running scan must never be marked failed.
 */
class StaleJobRecoveryTest {

    private static final Set<String> LIVE_NODES = Set.of("node-a", "node-b");

    @Test
    void recoversJobsWithoutRecordedOwner() {
        assertTrue(ScanJobService.isRecoverable(null, "node-b", LIVE_NODES));
        assertTrue(ScanJobService.isRecoverable("  ", "node-b", LIVE_NODES));
    }

    @Test
    void recoversJobsOwnedByThisNode() {
        assertTrue(ScanJobService.isRecoverable("node-b", "node-b", LIVE_NODES));
    }

    @Test
    void keepsJobsOwnedByLivePeers() {
        assertFalse(ScanJobService.isRecoverable("node-a", "node-b", LIVE_NODES));
    }

    @Test
    void recoversJobsOwnedByDeadPeers() {
        assertTrue(ScanJobService.isRecoverable("node-a", "node-b", Set.of("node-b")));
    }

    @Test
    void periodicSweepIgnoresJobsOwnedByThisNode() {
        assertFalse(ScanJobService.isAbandoned("node-b", "node-b", Set.of("node-b")));
        assertFalse(ScanJobService.isAbandoned("node-b", "node-b", Set.of()));
    }

    @Test
    void periodicSweepIgnoresJobsWithoutOwner() {
        assertFalse(ScanJobService.isAbandoned(null, "node-b", Set.of("node-b")));
        assertFalse(ScanJobService.isAbandoned("  ", "node-b", Set.of("node-b")));
    }

    @Test
    void periodicSweepKeepsLivePeersWork() {
        assertFalse(ScanJobService.isAbandoned("node-a", "node-b", LIVE_NODES));
    }

    @Test
    void periodicSweepRecoversDeadPeersWork() {
        assertTrue(ScanJobService.isAbandoned("node-a", "node-b", Set.of("node-b")));
        assertTrue(ScanJobService.isAbandoned("node-a", "node-b", null));
    }
}
