# 11: Scan comparison and scan health MCP tools

**What to build:** compare_scans(jobA, jobB) reports new, fixed and persistent findings between two jobs. get_scan_health() reports stuck RUNNING jobs, persistence errors and failing scanners.

**Blocked by:** 01, 09

**Status:** ready-for-agent

- [ ] compare_scans classifies new, fixed and persistent findings for two real jobs.
- [ ] get_scan_health surfaces the stuck jobs and failing scanners of this deployment.
- [ ] Both tools are read-only.
