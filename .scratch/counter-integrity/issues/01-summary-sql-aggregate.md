# 01: /findings/summary SQL aggregate

**What to build:** The findings summary computes severity counts, top components and the total directly in the database, so the response no longer materializes every finding in memory.

**Blocked by:** None (can start immediately)

**Status:** ready-for-agent

- [ ] Severity counts come from a GROUP BY query.
- [ ] Top components come from a GROUP BY query limited to 25.
- [ ] The total comes from a COUNT in the same read.
- [ ] An integration test with more rows than a page proves the numbers are the full-set values.
