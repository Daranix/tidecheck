# 01: Stuck-job recovery and FAILED-on-persist-error

**What to build:** A scan job never stays RUNNING after its scanner processes finish. If findings persistence fails, the job becomes FAILED with the error message and the scanner result count, and stale RUNNING jobs older than a configurable timeout are recovered to FAILED with a diagnostic note. The outcome is visible in the scan history and through the scan-status surface.

**Blocked by:** None (can start immediately)

**Status:** ready-for-agent

- [ ] A persistence failure transitions the job to FAILED instead of leaving it RUNNING.
- [ ] A stale RUNNING job past the timeout is recovered to FAILED with a diagnostic note.
- [ ] The image/scan history shows the FAILED state and the reason.
