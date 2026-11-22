# Delta for local-auth

## ADDED Requirements

### Requirement: Local authentication
MUST authenticate all dashboard and API access, hash credentials, secure sessions, and deny anonymous access.

#### Scenario: Successful login
- GIVEN valid local credentials
- WHEN a user logs in
- THEN a session opens and views load

#### Scenario: Anonymous request
- GIVEN no session
- WHEN a protected resource is requested
- THEN access is denied
