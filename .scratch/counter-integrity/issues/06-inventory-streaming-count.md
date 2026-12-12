# 06: Code inventory streaming line count

**What to build:** Line counting and per-language stats stream through each file without the 2 MiB per-file cap; any remaining guard is surfaced as a truncated inventory instead of silently undercounting.

**Blocked by:** None (can start immediately)

**Status:** ready-for-agent

- [ ] A file larger than 2 MiB is fully counted.
- [ ] Memory stays bounded (streaming, no full file retention).
- [ ] If a guard remains, the inventory reports truncation.
