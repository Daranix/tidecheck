# Delta for multiarch-packaging

## ADDED Requirements

### Requirement: Multi-arch images and compose
MUST publish amd64 and arm64 images and provide compose bound to localhost by default.

#### Scenario: Images and stack
- GIVEN built artifacts
- WHEN images build and compose starts
- THEN both run on localhost

#### Scenario: Unsupported architecture
- GIVEN an unsupported architecture
- WHEN its image is requested
- THEN no matching manifest exists
