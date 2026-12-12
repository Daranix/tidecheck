# 06: Current-vs-raw findings aggregate per image

**What to build:** The dashboard and MCP expose a distinct "current findings" aggregate per image (latest completed scan, deduplicated by image + vulnId + component) alongside the raw row total, labelled so the raw total is not mistaken for distinct vulnerabilities.

**Blocked by:** None (can start immediately)

**Status:** ready-for-agent

- [ ] Both numbers are exposed and clearly labelled.
- [ ] The deduplicated aggregate ignores findings from superseded scans of the same image.
- [ ] A test with the same CVE across two scans proves the raw total counts twice and the current total does not.
