# 10: Finding detail MCP tool

**What to build:** get_finding_detail(findingId) returns the finding with CVSS, EPSS, KEV status, fixed version and per-scanner sources when available, degrading gracefully when enrichment is unavailable.

**Blocked by:** 09

**Status:** ready-for-agent

- [ ] The tool returns the detail for a known finding id.
- [ ] Enrichment fields are present when available and absent without error otherwise.
- [ ] An unknown id returns a clear error.
