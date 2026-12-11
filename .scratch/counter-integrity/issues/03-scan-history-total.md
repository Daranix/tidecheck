# 03: Scan history real total and server paging

**What to build:** The scan history returns the real total from a SQL count and pages on the server. The frontend stops pinning 100 jobs, so an image with more scans shows the correct total and later pages contain rows.

**Blocked by:** None (can start immediately)

**Status:** ready-for-agent

- [ ] The backend returns a COUNT-based total and a page for the requested offset/size.
- [ ] The frontend no longer sends a fixed 100 limit.
- [ ] An image with more than one page of scans shows the real total and non-empty page 2.
- [ ] Existing page/size query parameters keep working.
