# 15: Fixed-version enrichment and hasFix filter

**What to build:** Findings carry the fixed version reported by the scanners, end to end: domain and persisted model, normalized scanner output, and the API/MCP view. Then `hasFix` filters findings that have a known fixed version.

**Blocked by:** 09

**Status:** ready-for-agent

- [ ] A finding with a fixed version exposes it in the API and MCP view.
- [ ] Existing findings without a fixed version stay valid after the migration.
- [ ] `hasFix` filters correctly and combines with the other search filters.
- [ ] Scanner parsers populate the fixed version for trivy and grype.
