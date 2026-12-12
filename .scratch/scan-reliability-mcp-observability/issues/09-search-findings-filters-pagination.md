# 09: search_findings filters and pagination

**What to build:** search_findings supports pagination (offset or cursor), multiple severities, exact vulnId, hasFix and a date range, while keeping the current filters and the declared total.

**Blocked by:** None (can start immediately)

**Status:** partial (hasFix split to ticket 15)

- [x] Offset/cursor pagination returns disjoint pages and a stable total.
- [ ] Multi-severity, exact vulnId, hasFix and date-range filters work together. (hasFix pending ticket 15)
- [x] Existing filter behavior is preserved by tests.

Note: delivered pagination, multi-severity, exact vulnId and date range in `0bc06ab` (merged `e5ad5ed`). `hasFix` needs fixed-version data that does not exist yet, so it moved to ticket 15.
