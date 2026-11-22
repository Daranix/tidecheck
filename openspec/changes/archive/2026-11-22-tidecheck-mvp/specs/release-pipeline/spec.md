# Delta for release-pipeline

## ADDED Requirements

### Requirement: CI and release flow
MUST validate builds on PR/push without publishing, draft `v*.*.*` releases with artifacts, publish ghcr on release.

#### Scenario: Release published
- GIVEN a `v*.*.*` tag and published release
- WHEN workflows run
- THEN a draft and multi-arch ghcr image exist

#### Scenario: Non-release event
- GIVEN a pull request
- WHEN CI runs
- THEN the build validates and nothing publishes
