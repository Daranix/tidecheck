# 13: Image inventory/SBOM MCP tool

**What to build:** get_image_inventory(imageId) returns the package inventory (SBOM) for an image when syft output is available, with a clear unavailable result otherwise.

**Blocked by:** 03

**Status:** ready-for-agent

- [ ] The tool returns packages with name, version and type for a scanned image.
- [ ] An image without inventory data returns a clear unavailable result.
- [ ] The tool is read-only.
