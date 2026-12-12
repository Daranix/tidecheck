# 04: Runtime scan concurrency control

**What to build:** The number of active parallel scan workers is adjustable at runtime. The environment property remains the default, a stored setting overrides it, the Settings UI exposes "Scan concurrency" with the effective value and pending queue, and MCP exposes get_scan_settings / update_scan_settings. The change takes effect without a restart.

**Blocked by:** 03

**Status:** ready-for-agent

- [ ] An operator can change scan concurrency from Settings and see the effective value.
- [ ] MCP can read and update the concurrency setting.
- [ ] The environment default still applies when no override exists.
