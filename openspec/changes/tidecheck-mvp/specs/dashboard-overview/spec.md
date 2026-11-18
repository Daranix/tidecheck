# Delta for dashboard-overview

## ADDED Requirements

### Requirement: Overview metrics
MUST present image and finding KPIs, recent activity, and all five shadcn-vue sidebar areas.

#### Scenario: Populated dashboard
- GIVEN stored images, findings, scans
- WHEN the dashboard opens
- THEN KPIs, activity and five areas show

#### Scenario: Empty state
- GIVEN no data
- WHEN the dashboard opens
- THEN zero KPIs render without error
