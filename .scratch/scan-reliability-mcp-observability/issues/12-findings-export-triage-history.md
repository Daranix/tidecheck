# 12: Findings export and triage history

**What to build:** export_findings(format: json|csv|sarif|cyclonedx) exports the current filtered findings, and the triage history of a finding (ignored flag changes and notes) is readable through MCP.

**Blocked by:** 09

**Status:** ready-for-agent

- [ ] Each export format produces a valid document for a filtered set.
- [ ] Triage history returns prior notes and ignored transitions for a finding.
- [ ] Both tools are read-only.
