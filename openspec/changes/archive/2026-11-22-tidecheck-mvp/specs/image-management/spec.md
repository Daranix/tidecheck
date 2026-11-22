# Delta for image-management

## ADDED Requirements

### Requirement: Image ingestion and inventory
MUST ingest by reference or archive without a docker socket and provide inventory CRUD.

#### Scenario: Successful ingestion
- GIVEN a valid source
- WHEN ingestion is requested
- THEN the image enters inventory

#### Scenario: Unreachable source
- GIVEN an unreachable source
- WHEN ingestion is requested
- THEN ingestion fails and inventory is unchanged
