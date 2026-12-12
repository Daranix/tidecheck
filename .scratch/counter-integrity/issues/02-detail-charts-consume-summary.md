# 02: Image detail charts consume the summary

**What to build:** The severity donut, scanner bars and top-component bars on the image detail page read the summary endpoint instead of fetching the 500-row backend maximum. The findings table keeps its own pagination.

**Blocked by:** 01

**Status:** ready-for-agent

- [ ] No chart request fetches the maximum findings page.
- [ ] The donut and bars match the summary for the same image.
- [ ] The stale comment claiming the charts are not limited is removed.
- [ ] The findings table still paginates independently.
