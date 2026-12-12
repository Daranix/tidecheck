# 03: Scanner outcome accounting and trivy cache serialization

**What to build:** Scanner cache access is serialized or per-job isolated so concurrent scans never collide on the trivy cache/database. A scanner that exits non-zero is recorded as FAILED in scanner activity, not COMPLETED. A job with at least one failed and one successful scanner is PARTIAL, derived consistently from the scanner outcomes rather than stored independently.

**Blocked by:** 02

**Status:** ready-for-agent

- [ ] Concurrent scans do not fail trivy with a cache/database lock error.
- [ ] A non-zero scanner exit is reported as FAILED in scanner activity.
- [ ] Job status and partial flag are derived from the same scanner outcomes.
