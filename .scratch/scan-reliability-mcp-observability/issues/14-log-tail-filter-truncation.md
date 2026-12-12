# 14: Log tail/filter and explicit truncation marker

**What to build:** inspect_scan_logs supports tail and level filtering, and error messages surfaced by MCP carry an explicit truncation marker with the full text available on request, instead of silent ellipsis.

**Blocked by:** 01

**Status:** ready-for-agent

- [ ] Logs can be fetched as a tail and filtered by level.
- [ ] A truncated error message is marked as truncated and the full text is retrievable.
- [ ] Existing offset-based reads still work.
