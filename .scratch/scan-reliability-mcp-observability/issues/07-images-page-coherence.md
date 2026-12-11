# 07: Images page coherence (staleness, filter buckets, size column)

**What to build:** The Images page never shows a previous scan's counts as if they belonged to a running scan: a RUNNING scan shows the previous counts labelled as stale. The filter chips plus RUNNING/PARTIAL buckets sum to the image total. The Size column shows a real value or is removed; a permanent dash is not acceptable.

**Blocked by:** 06

**Status:** ready-for-agent

- [ ] A RUNNING image with previous counts labels them as stale.
- [ ] Filter buckets sum to the total image count.
- [ ] The Size column is populated from metadata or removed.
