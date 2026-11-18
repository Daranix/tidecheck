# Delta for scanner-orchestration

## ADDED Requirements

### Requirement: Multi-scanner jobs
MUST run Trivy, Grype, Syft and Dockle async and store findings plus raw reports in one findings model.

#### Scenario: Completed scan
- GIVEN an image and scanners
- WHEN a scan starts
- THEN findings and raw reports persist per scanner

#### Scenario: Partial scanner failure
- GIVEN one scanner fails
- WHEN the job ends
- THEN that scanner fails, others remain
