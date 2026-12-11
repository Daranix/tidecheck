# 04: Dashboard 24h window and labels

**What to build:** Success rate and scanner activity are computed over finished jobs of the last 24 hours by `finishedAt`, labelled "last 24h". Any remaining sampled breakdown keeps its "recent jobs" note.

**Blocked by:** None (can start immediately)

**Status:** ready-for-agent

- [ ] Success rate and scanner activity use finished jobs from the last 24 hours.
- [ ] The window is visible in the UI label.
- [ ] The scan-status breakdown keeps an explicit note where it is still a sample.
- [ ] A test with jobs inside and outside the window proves the boundary.
