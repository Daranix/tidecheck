# 02: Durable findings writes under SQLite contention

**What to build:** Findings persistence survives SQLite contention. The writer retries on SQLITE_BUSY with bounded backoff, the SQLite connection uses busy_timeout and WAL, and no findings are silently dropped. If retries are exhausted the job ends FAILED per ticket 01 rather than losing the batch.

**Blocked by:** 01

**Status:** ready-for-agent

- [ ] Concurrent scan writers no longer lose finding rows to SQLITE_BUSY.
- [ ] Exhausted retries fail the job with the persistence error instead of a silent drop.
- [ ] A regression test reproduces the contention (two writers) and passes after the fix.
