# Delta for repository-connections

## ADDED Requirements

### Requirement: Repository connections
MUST provide connection CRUD with credentials and never return stored secrets in plaintext.

#### Scenario: Connection created
- GIVEN valid credentials
- WHEN a connection is saved
- THEN pulls work and no secret is returned

#### Scenario: Invalid credentials
- GIVEN invalid credentials
- WHEN the connection is validated
- THEN validation fails and nothing persists
