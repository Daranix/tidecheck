package io.tidecheck.ai;

import java.util.Optional;
import java.util.UUID;

interface FindingLookup {

    Optional<FindingContext> findByFindingId(UUID findingId);
}
