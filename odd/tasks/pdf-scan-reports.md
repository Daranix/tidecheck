# PDF vulnerability reports from a completed scan job

Branch: feature/pdf-scan-reports · Delivery: ask-on-risk (single PR by default) · Forecast: ~1.2k-1.8k authored lines · Test runners: `mvn -B verify` (backend), `npm run typecheck` + `npm run test:unit` (frontend)

## Specs

S1. Report generation is scoped to exactly one scan job: it renders the findings and metadata already persisted for that job. No trend, no cross-scan comparison, no live rescan.

S2. The scan detail page offers a dropdown with three report types: `Executive report` / `Informe ejecutivo`, `Technical report` / `Informe técnico`, `Combined report` / `Informe combinado`, plus a button that downloads the selected report.

S3. The PDF is produced server-side from HTML + CSS templates rendered in-process by OpenHTMLtoPDF (pure Java; no browser, no external process). Templates are print-first: layout uses tables and blocks, because the engine supports CSS 2.1-level features only.
   - Supported and used: `@page` margin boxes, `counter(page)` / `counter(pages)`, running headers/footers, `target-counter` for the table of contents, `page-break-*` / `break-*`, `widows`.
   - Not used: flexbox, grid, JavaScript, transparency/opacity (badge colors are explicit RGB), `calc()`, `clamp()`, viewport units (`vw`/`vh`).
   - HTML is pre-parsed with Jsoup before being handed to the renderer.

S4. The pipeline is stateless: `GET /api/scans/{id}/report?type=executive|technical|combined&locale=en|es` returns `application/pdf` with an attachment filename. No generated report is stored, listed, emailed, or scheduled in v1. No MCP tool is added in v1.

S5. Executive report content: cover with the Tidecheck/branding block, scan metadata (image reference, scan date, scanners used), severity summary with counts and a chart, the top N critical/high findings explained in plain language, a triage-status breakdown, and recommendations.

S6. Technical report content: cover and scan metadata, the full findings table grouped by severity and then by package, per-finding detail (CVE/identifier, package, installed vs fixed version, CVSS/severity, triage status, location, reference links, AI explanation when one exists), and an appendix listing the raw scanner artifacts available for the job.

S7. Combined report = executive sections followed by technical sections, with a table of contents whose entries carry page numbers (`target-counter`).

S8. Every finding of the scan is included; there is no silent cap or truncation. Rows never split across pages. The only bounded selection is the "top N" summary of the executive report.

S9. Report language follows the `locale` parameter (`en` default, `es` supported). Every user-facing string lives in a typed labels catalog (`ReportLabels`) passed to the template; no text is hardcoded in the template.

S10. Access reuses the existing authorization for reading scans and findings (same roles/scopes). No new permission is introduced, and v1 adds no report-specific audit trail.

S11. Branding comes from a new Settings section: company name, logo upload (PNG or SVG, falling back to the Tidecheck logo), footer note (for example a confidentiality notice), and accent color. Page size is fixed A4.

S12. Tests: HTML content assertions per report type plus a PDF smoke test that renders the three types, extracts text with PDFBox and asserts the expected CVEs, section titles, and a non-zero page count. No binary golden PDF and no brittle HTML snapshot is committed. Existing behaviors sharing the changed code keep their own regression tests.

S13. Code analysis jobs have their own on-demand PDF report: `GET /api/code-repositories/{id}/code-analysis/{jobId}/report?type=executive|technical|combined&locale=en|es`, with the same three types, the same branding and the same stateless rules as S4.

S14. Code report content: cover and repository metadata (name, git URL, branch, commit, job status, duration, analyzed files and lines), executive sections (severity summary, top findings, triage status, recommendations), technical sections (findings grouped by severity, each with rule id, file and line range, message, code snippet when present, and triage status) and an appendix with the analyzed file/line counts.

S15. The code report reuses the existing renderer, PDF adapter, branding port and en/es labels. Code findings are ordered by severity, then file path, then start line.

S16. The frontend offers the report dropdown in the latest-analysis card and in every analysis history row that has a job, downloading through the same blob helper.

S17. Authorization is the same as reading code analysis. No report is stored, emailed, scheduled or exposed through MCP.

S18. Tests: unit tests for the code report model/template and its PDF smoke test, and the integration test covers the code analysis report endpoint.

## Tasks

| ID | Specs | Description | Route | Status |
|----|-------|-------------|-------|--------|
| T1 | S3 | Backend `feature/reporting` slice skeleton (hexagonal: domain/application/ports/adapters) and the OpenHTMLtoPDF output adapter with Jsoup pre-parsing. | inline | done (8351a7a) |
| T2 | S1,S4,S5,S6,S7,S8 | Report model + query of the scan job's findings; section assembly for the three types; REST endpoint returning the PDF. | inline | done (8351a7a) |
| T3 | S9 | Labels catalog for `en`/`es`; `locale` parameter wiring. | inline | done (8351a7a) |
| T4 | S10 | Reuse scan/finding read authorization on the endpoint. | inline | done (8351a7a) |
| T5 | S11 | Branding settings: persistence (settings store), logo storage, defaults, exposed in the settings API. | inline | done (1f26601) |
| T6 | S11 | Frontend Settings section for the branding fields. | inline | done (97fbb8a) |
| T7 | S2 | Frontend dropdown + download action in the scan detail page; i18n keys. | inline | done (97fbb8a) |
| T8 | S12 | Backend HTML content and PDF smoke tests; frontend unit tests for the dropdown/download. | inline | done (8351a7a, 97fbb8a) |
| T9 | all | Full verification: backend `mvn -B test`, frontend typecheck + unit tests + build; PDF text inspection of the three types. | inline | done (see L8) |
| T10 | S13,S15,S17 | Backend code report: code report model, data port + Panache adapter, use case, REST endpoint. | inline | done (d67df45) |
| T11 | S14 | Code report template and code-specific labels (en/es). | inline | done (d67df45) |
| T12 | S16 | Frontend report dropdown in the latest analysis card and history rows; API helper and i18n. | inline | done (9448bc8) |
| T13 | S18 | Code report unit tests, PDF smoke test and integration coverage. | inline | done (d67df45, 9448bc8) |
| T14 | all | Verification of the code report extension. | inline | done (see L11) |

T5/T6 (frontend branding) and T1-T4 (backend pipeline) are independent and may be launched as parallel writers in one turn if that ever becomes worthwhile; with the current size they run inline, one after another.

## Log

L1 (verbatim user request):
"Planifica la construccion de una nueva feature, basicamente quiero ser capaz de generar informes en PDF a partir de un escaneo de vulnerabilidades ejecutado, los PDFS se deben formar a partir de formatos amigables y faciles de editar (como HTML por ejempo o no se si seria posible incluso con React) que deberia tener en cuenta ?"

L2 (verbatim user answers, round 1):
"Q1: Un boton desplegable con las opciones: informe ejecutivo, informe tecnico y informe combinado
Q2: a
Q3: a, aunque me gustaria algo mas ligero que playwright busca alternativas"

L3 (verbatim user answers, round 2):
"Q1: A
Q2: Me encaja.
Q3: A
Q4: Configurable minimo, agregar una seccion en settings para la configuracion de todo este apartado"

L4 (verbatim user answer, round 3):
"si a todas las recomendaciones"

L5: Facts and decisions recorded while drafting the specs:
- The frontend is Vue 3 (Vite + TypeScript), not React; the "React" option in L1 does not apply.
- OpenHTMLtoPDF capabilities were checked against its documentation via Context7 (no web search was available in the session): `@page` margin boxes, counters, running elements, `target-counter` are supported; flexbox, grid, JavaScript, transparency, `calc()` and viewport units are not.
- The lighter-than-Playwright renderer choice is OpenHTMLtoPDF running in-process; Playwright is dropped entirely for this feature.
- Delivery under `ask-on-risk`: a chained/stacked PR is offered only when the running count exceeds ~400 authored lines and the user asks to publish.

L6: Implementation discoveries that changed the plan:
- S9 amended: `@MessageBundle` needs CDI wiring in the template engine, which would make the template untestable in a plain unit test. A typed `ReportLabels` map passed as template data gives the same en/es coverage without CDI.
- S12 amended: HTML content assertions are used instead of golden snapshots; the PDF smoke test renders all three types and extracts their text.
- Qute treats every `{` as an expression, so the CSS cannot live in the template. `report.css` is a static resource injected as a `RawString`; the accent color is the only dynamic value (validated hex).
- OpenHTMLtoPDF consumes XHTML: Jsoup must emit XML syntax (self-closed void elements, XHTML escaping) and the lowercase HTML doctype must be dropped.
- `target-counter(attr(href), page)` throws an NPE when the generated box is floated and its owner is inline. The working shape is a table cell (or block) holding `href` with a non-floated `::after`.

L7: Commits: 8351a7a (reporting backend), 1f26601 (branding settings backend), 97fbb8a (frontend).

L8 (verification evidence, 2026-12-09):
- `backend`: `mvn -B test` -> "Tests run: 225, Failures: 0, Errors: 0, Skipped: 0", BUILD SUCCESS (includes ArchitectureTest with 7 rules). `mvn -B verify` was not run to the end; the suite is the same `test` phase plus JaCoCo.
- `frontend`: `npm run typecheck` exit 0; `npx vitest run` -> 36 files / 140 tests passed; `npm run build` -> built successfully.
- PDF inspection is automated: the smoke test extracts the text of the executive, technical and combined PDFs and asserts their sections.
- Runtime smoke with the packaged app (SQLite profile, fresh database): startup OK, admin login 200, `GET /api/settings` returned the branding defaults (`#0f766e`), the report endpoint answered 404 for a missing job and 400 for an unknown type.

L9 (integration coverage, 2026-12-09): added `ReportApiIntegrationTest` (`@QuarkusTest`, SQLite profile) and ran it with `mvn -B test -Pintegration -Dtest=ReportApiIntegrationTest` -> 2 tests passed. It persists an image, a completed scan job and a HIGH finding, downloads the executive, technical and combined PDFs over HTTP and extracts their text with PDFBox. Docker is not needed for the SQLite profile; the default Postgres profile still needs it.

L10 (verbatim user request):
"En los analisis de codiogo no veo la opcion por ningun lado para generar informe"

L10 decision: code analysis is a separate aggregate (`CodeAnalysisJob` + `CodeAnalysisFinding`), so the scan report never covered it. The extension mirrors the approved design: one report per analysis job, the same three types, endpoint under `/api/code-repositories/{id}/code-analysis/{jobId}/report`, and the dropdown in the latest-analysis card and history rows. Reopens the feature with S13-S18 and T10-T14.

L11 (verification evidence of the extension, 2026-12-09):
- `backend`: `mvn -B test` -> "Tests run: 234, Failures: 0, Errors: 0, Skipped: 0", BUILD SUCCESS. `mvn -B test -Pintegration -Dtest=ReportApiIntegrationTest` -> 3 tests passed (the code report is downloaded over HTTP and its text asserted).
- `frontend`: `npm run typecheck` exit 0; `npx vitest run` -> 36 files / 141 tests passed.
- Shared formatting was extracted to `ReportFormat`; `ReportItem` lets the severity and triage counters serve both finding kinds.
- The report dropdown is now the shared `ReportDownloadMenu` component, used by the scan detail and the code analysis views.
