# Delta for scheduled-scans

## ADDED Requirements

### Requirement: Cron schedules and history
MUST provide schedule CRUD and log each run with status and timestamp.

#### Scenario: Triggered run
- GIVEN an active schedule
- WHEN its cron time arrives
- THEN a scan runs and history logs it

#### Scenario: Invalid cron
- GIVEN malformed cron
- WHEN the schedule is saved
- THEN it is rejected with an error
