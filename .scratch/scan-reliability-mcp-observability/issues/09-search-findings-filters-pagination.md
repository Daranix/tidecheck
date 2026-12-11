# 09: search_findings filters and pagination

**What to build:** search_findings supports pagination (offset or cursor), multiple severities, exact vulnId, hasFix and a date range, while keeping the current filters and the declared total.

**Blocked by:** None (can start immediately)

**Status:** ready-for-agent

- [ ] Offset/cursor pagination returns disjoint pages and a stable total.
- [ ] Multi-severity, exact vulnId, hasFix and date-range filters work together.
- [ ] Existing filter behavior is preserved by tests.
