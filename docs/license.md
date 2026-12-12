# License and provenance

## Tidecheck

Tidecheck is released under the **MIT License** (see [`LICENSE`](../LICENSE)). Third-party components keep their own licenses, listed below.

Tidecheck is an independent implementation built from the requirements in `RFP.txt`. No HarborGuard source code was copied, translated or vendored into this repository.

## HarborGuard

[HarborGuard](https://github.com/HarborGuard/HarborGuard) is distributed under **AGPL-3.0**. It was used only as a **functional reference**: the choice of Trivy, Grype, Syft and Dockle, and the general shape of the dashboard, informed the requirements. The backend, frontend, schema, pipelines and UI in this repository were written from scratch and do not contain HarborGuard code, assets or text.

If you redistribute a derivative that does include HarborGuard code, consult the upstream AGPL-3.0 license and its obligations separately.

## Third-party scanners

The container images install pinned scanner binaries at build time:

| Component | Version | Upstream |
|---|---|---|
| Trivy | 0.76.2 | `aquasecurity/trivy` |
| Grype | 0.122.1 | `anchore/grype` |
| Syft | 1.57.2 | `anchore/syft` |
| Dockle | 0.4.15 | `goodwithtech/dockle` |

Each binary remains under its upstream license; Tidecheck does not relicense it. `scanners/checksums-sha256.txt` records the official release checksums verified during the image build.

## Base images and runtime packages

Container bases are pinned by manifest digest in the Dockerfiles (Maven, Alpine, Eclipse Temurin, UBI9 minimal, Node, nginx-unprivileged and the Quarkus Mandrel builder). `skopeo` and `curl` are installed from each base distribution's repositories and keep their respective licenses. Generated SBOMs are attached to releases and attested to published images.

## GitHub Actions

All workflow actions are pinned to full commit SHAs with version comments, so the audited revisions are the ones executed.
