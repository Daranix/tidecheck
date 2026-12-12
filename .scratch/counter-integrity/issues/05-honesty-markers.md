# 05: Honesty markers (registry catalog, scan status, Semgrep, AI fallback)

**What to build:** Every capped list or number that the user can reach says so:
- the registry catalog exposes a truncation marker and the UI shows it ("50+");
- `get_scan_status` returns `total` and `hasMore`;
- Semgrep snippets and paths carry a truncation flag and an ellipsis;
- the AI fallback `searchFindings` uses the payload total, not the first page length.

**Blocked by:** None (can start immediately)

**Status:** ready-for-agent

- [ ] The registry catalog payload flags truncation and the UI renders it.
- [ ] `get_scan_status` includes `total` and `hasMore` with the default limit unchanged.
- [ ] A cut Semgrep snippet ends with an ellipsis and a truncation flag.
- [ ] The AI fallback reports the real total.
