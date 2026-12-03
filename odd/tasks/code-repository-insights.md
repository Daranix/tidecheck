# Code repository insights

Objective: make the code repository section self-explanatory — inventory of the analysed source, file listing, inline scan history, and vulnerability counts in the list.
Branch: `main` · Delivery: local commits per work unit · Runner: `mvn -B test`, `npx vitest run`, `npx playwright test`

## Specs

- **S1** The code repository list shows how many vulnerabilities each repository has from its latest completed analysis, and `–` when no analysis is available.
- **S2** Opening a code repository shows a summary of the code that exists: file count, line count, and the language breakdown.
- **S3** The detail page lists the analysed files with language, line count, and findings per file.
- **S4** The detail page lists the analyses (scans) inline, so the history sheet is not required to see them.
- **S5** A scan row still opens the findings for that analysis.
- **S6** The container registry list no longer has a "Credentials" column.
- **S7** Inventory is bounded: known text extensions only, dependency/build directories skipped, at most 5000 files, and the UI states when the listing was truncated.
- **S8** An analysis that cannot read part of the tree still completes; inventory failures never fail the job.
- **S9** E2E tests locate elements by identifier (`data-testid`), not by visible text or role.
- **S10** Findings for a scan live on their own page at `code-repositories/:id/scan/:scanId/findings`, reached from the scan row and from the list, instead of inside a sheet.
- **S11** The findings page shows the run header (commit, start, end, duration), a severity breakdown used as filters, a text filter, and one card per finding with rule, location, message, and highlighted snippet.
- **S12** A finding's snippet is the real source at the reported lines, read from the analysed checkout, so it never shows Semgrep's `requires login` placeholder.
- **S13** Files and Analyses are two tabs on the repository detail page instead of two stacked cards.
- **S14** The analysed files render as a collapsible tree (directories first, alphabetical), each file showing its language, line count and severity badges; the filter prunes the tree and expands its matches.
- **S15** The languages card shows one bar split into per-language segments with distinct colours, plus a legend with each language's colour, file count and line count.
- **S16** Findings are grouped by file; every finding is a hunk tinted with its severity colour and its description is revealed on hover.
- **S17** Clicking a file that has findings opens its full source in a side panel, with every finding's line range marked in its severity colour and the finding details listed next to it.
- **S18** The finding hover detail is aligned with its card, capped in height with internal scrolling, and the tabs and their description have comfortable spacing instead of sitting flush against each other.
- **S19** Every scan stores the full content of the files it flagged, reachable at `code-repositories/:id/scan/:scanId/file/<path>`: the page shows that scan's file tree on the left (the selected file kept in the URL) and the whole source with its marked findings on the right, and the same page is linked from the findings page.
- **S20** The file source page does not list the findings above the code; hovering any line covered by a finding reveals its severity, rule, description and line range.
- **S21** The findings detail follows the pointer: it opens just below the cursor, only when the pointer rests on a flagged line, and never covers the line being read.
- **S22** The scan file tree stays visible while the source scrolls, and the Analyses tab offers a destructive action that removes every old run while keeping the latest completed analysis.
- **S23** The Files tab is two blocks side by side: the file tree and a preview of the selected file's stored source with its marked findings, instead of navigating to another page.

## Tasks

- T1 backend inventory + persistence + summary endpoint (S2, S3, S7, S8) — done
- T2 detail page: summary, languages, files, inline scans (S2, S3, S4, S5) — done
- T3 list vulnerabilities column + registry credentials removal (S1, S6) — done
- T4 docs + tests, including `data-testid` selectors in e2e (S1–S9) — done
- T5 findings page + card, sheet removed, routes rewired, unit and e2e coverage (S10, S11) — done
- T6 finding snippets read from the checkout instead of Semgrep's redacted `extra.lines` (S11, S12) — done
- T7 detail page: Files/Analyses tabs and a collapsible file tree (S13, S14) — done
- T8 languages card: single segmented bar with legend (S15) — done
- T9 findings page: per-file groups, severity-coloured hunks, hover description (S16) — done
- T10 backend: persist the source of flagged files per run and serve it with the run's findings (S17) — done
- T11 frontend: file content sheet with marked lines, opened from the file tree (S17) — done
- T12 UI polish: aligned/bounded hover detail, roomier tabs and description (S18) — done
- T13 file source page: route with the path in the URL, scan file tree in a left sidebar, source on the right, links from the findings page, sheet removed (S19) — done
- T14 file source page: findings moved off the top of the panel into a per-line hover card on every marked line (S20) — done
- T15 file source page: pointer-following findings panel, sticky scan tree, and a "clear old scans" action that keeps the latest completed run (S21, S22) — done
- T16 Files tab: master-detail layout with the inventory tree and an inline source preview, reusing the shared `CodeFileSource` component (S23) — done

## Verification

- `npx vue-tsc --noEmit` (frontend): clean.
- `npx eslint` (changed files): clean.
- `npx vitest run`: 133 tests in 24 files, all passing (includes `analysis-insights.spec.ts`,
  `code-snippet.spec.ts`, `file-tree.spec.ts`, `scan-file-tree.spec.ts`, `finding-groups.spec.ts`,
  and the updated `views.spec.ts`).
- `npx playwright test`: 22 e2e tests, all passing (navigation + workflows, including the file
  source page opened from the repository tree and from the findings page).
- `mvn -B test -Djacoco.skip=true -DargLine=-Xmx4g`: 185 tests, 1 failure in `RoleGateTest`
  (pre-existing: it expects a `Map` but `AuthResource` returns the `LoginView` record; neither file is
  part of this change). `ScanExecutorTest` used to OOM the fork because its mock returned a job
  forever while `ScanExecutor.processQueuedJobs()` loops until `claimQueued` is empty; the mock now
  returns the job once and then an empty list.
- `mvn -q test`: 185 tests, 1 failure in `RoleGateTest` (pre-existing, unrelated). `ApiIntegrationTest`
  passes in full, including the new `clearOldCodeAnalysesKeepsLatestCompletedRunAndItsFindings`; the
  two OpenAPI contract assertions that used to fail now pass because the new DELETE endpoint is
  documented.

## Log

- L1 (user): "Podriamos hacer mejoras en el apartado de Code Repository? a nivel UI/UX Ahora mismo no cuadra mucho el diseño del flujo basicamente al acceder a un code repository deberia haber un resumen del codigo que existe, listado de ficheros y listar los escaneos no tener que abrirlo desde "Code analysis history" tambien en el listado de code repository ver cuantas vulnerabilidades tiene (el reporte) si es que esta disponible sino mostrar un "-" en Container Registry me sobra la columna "Credentials""
- L2 (user): "En relacion a los test e2e, utilizar identificadores o data-testid para obtener los elementos evitar cosas como getByText o getByRole"
- L3 (user): "Ahora me gustaria que los Code Findings salgan en una pagina propia, code-repositories/:id/scan/:scanId/findings, y mejorar su UI"
- L3 outcome: `CodeFindingsView.vue` renders the run header, severity filters and finding cards with Shiki-highlighted snippets; `CodeFindingCard.vue` and `lib/codeSnippet.ts` back it. `CodeAnalysisHistorySheet.vue` was deleted and both entry points now link to the new route, so the `/code-repositories/:id?analysisFindingId=…` deep link is replaced by the explicit scan URL. The list's history button is now a link to the repository detail page.
- L4 (user): "semgrep: Unable to remove Git checkout directory"
- L4 diagnosis: the job's error was `semgrep: <message>` because `GitSourceCheckout.Checkout.close()` runs inside the try-with-resources after the semgrep stage, and `deleteDirectory` threw whenever a path could not be deleted. Git for Windows marks `.git/objects` files read-only, and `Files.delete` rejects them with `AccessDeniedException`, so a successful scan ended up `FAILED`.
- L4 fix: cleanup is best-effort and logged, never thrown: `deleteDirectory` retries three times with a 50 ms pause, clears `dos:readonly` on `AccessDeniedException`, tolerates an already-missing directory, and logs a warning instead of masking the analysis. `GitSourceCheckoutTest` gained `removesAReadOnlyCheckoutDirectory` and `toleratesACheckoutDirectoryThatIsAlreadyGone` (the latter fails on the old code on every OS because `Files.walk` on a missing directory was wrapped into the same exception).
- L5 (user): "The code blocks shows \"requires login\""
- L5 diagnosis: every stored finding had `code_snippet = 'requires login'`. Reproduced by running the adapter's exact command (`semgrep --json --no-git-ignore --max-target-bytes 524288000 .`) against a fresh clone: Semgrep 1.187.0 emits `"lines":"requires login"` and `"fingerprint":"requires login"` for every result when the OSS engine is not logged in. `SemgrepAdapter` copied `extra.lines` straight into `codeSnippet`, so the placeholder reached the database and the findings page.
- L5 fix: `SemgrepAdapter` now reads the matched line range from the analysed checkout (`readLines`, bounded by `MAX_TEXT_LENGTH`, path checked against the source root) and only falls back to `extra.lines` when the file cannot be read, dropping the placeholder. `SemgrepAdapterTest` gained `readsTheCodeSnippetFromTheCheckout` and `dropsTheLoginPlaceholderWhenTheSnippetCannotBeRead`.
- L6 (user): "los findings tienen que salir agrupados por fichero, y las lineas marcadas con el color de la severidad del finding, y al pasar el raton que salga la descripcion"
- L6 outcome: `lib/findingGroups.ts` groups findings per file (worst severity first, then path, findings ordered by line) with per-file severity counts. `CodeFindingHunk.vue` replaces the old card: the snippet lines carry the severity tint (`severityMarkClass`) and the message is shown in a `HoverCard`; `CodeFileFindingGroup.vue` renders a card per file. `views.spec.ts` and the e2e flow now assert `finding-file-*` and `finding-description-*`.
- L7 (user): "la lista de ficheros y analisis debe estar en 2 tabs, y los ficheros mostrarse como arbol no como lista"
- L7 outcome: the detail page wraps Files and Analyses in `Tabs` (`detail-tab-files` / `detail-tab-analyses`). `lib/fileTree.ts` nests the inventory into directories, aggregating files, lines and severity counts; `CodeFileTree.vue` + `CodeFileTreeNode.vue` render it collapsed by default and force-expand while filtering. The paged files table, its page state, and the now-unused `filePath`/`fileLanguage`/`fileLines`/`codeAnalysisFileLocation` i18n keys were removed.
- L8 (user): "los lenguajes que salgan en una sola barra dividida en colores distintos por lenguaje"
- L8 outcome: `languageSegments` assigns each language a stable colour from `LANGUAGE_PALETTE` and sizes segments by lines; the languages card renders one stacked bar (`data-testid="language-bar"`) plus a legend with colour dot, files, lines and share per language. `analysis-insights.spec.ts` covers segment ordering and colour stability.
- L9 (user): "El hover en los finding sale algo descuadrado, al hacer click en un fichero, me gustaria ver el fichero completo pero con los findings marcados. el margen de las tabs es muy pequeño y el textcto de Every analysed source esta muy pegado"
- L9 decision: the checkout is deleted after an analysis, so the full file must be persisted. Only files with findings are stored (`code_analysis_file_contents`, 256 KB per file, 8 MB per run), because storing the whole inventory would bloat every run; the file tree therefore only opens files that carry findings.
- L9 outcome: `CodeSourceFiles.read` reads a bounded UTF-8 slice inside the checkout; `CodeAnalysisService` stores one row per distinct flagged path during `execute` and exposes `fileContent`, served by `GET /code-repositories/{id}/code-analysis/{jobId}/file?path=…`. The frontend adds `CodeAnalysisFileContent`, `loadCodeAnalysisFile`, `lib/fileMarks.ts` and `CodeFileSheet.vue` (whole file highlighted, each finding range tinted by severity, findings list scrolls to its line); file tree rows with findings are buttons that emit `open`. The hover detail is now `align="start"` with collision padding, a bounded width, and an internal scroll area, and the inventory tabs gained a real gap (`gap-5`, taller tab list) so the description no longer sits flush against them.
- L10 (user): "Almacenar de cada escaneo los ficheros afectados contenido completo y poder verlos a partir de /code-repositories/2/scan/:scanId/file/(ruta del fichero) y navegar desde el menu, a la izq se vera el tree manteniendo la view esa, pero en el lateral"
- L10 decision: the file's route carries `pathMatch`, so the selected file lives in the URL and survives reloads/back-forward; the sheet could not, and the request asked for a page. The backend already stores the source per flagged file (L9), so no new persistence was needed. Only flagged files are listed because those are the only ones whose content is stored.
- L10 outcome: `CodeFileView.vue` is the new page at `code-repositories/:id/scan/:scanId/file/:pathMatch(.*)*` (`name: code-file`): left card shows the scan's affected-file tree (`lib/scanFileTree.ts` + `ScanFileTreeNode.vue`, auto-expanding to the active file), right card shows the whole source with severity marks and the file's findings. Opening a URL without a path redirects to the first affected file. `CodeFileSheet.vue` was deleted; the repository file tree now routes to this page, and each finding-file group on the findings page links to it (`finding-file-open-*`, `viewFile` i18n). Unit coverage: `scan-file-tree.spec.ts` (nesting, numeric sort, only handed-in files) and `views.spec.ts` gained the `code-file` route; e2e covers the tree → page flow, the direct numbered URL, and findings → page.
- L11 (user): "En lugar de mostrar arriba todos los warnings deben aparecer al hacer hover"
- L11 outcome: the findings list that sat above the source in `CodeFileView.vue` was removed; each code line inside a finding range is now a `HoverCard` trigger (via `HoverCardTrigger as-child` on `CodeBlockLine`, so the grid and CSS line numbers are untouched) whose card shows every finding touching that line (severity, rule, message, line range). Unmarked lines stay plain `CodeBlockLine`s, so the number of popovers is bounded by the flagged lines. `markAt`/`markClass` replace the inline `marks.get(...)!` expressions, and the e2e file-source test now hovers `file-source-line-2` and asserts `file-source-finding-77` and its message.
- L12 (user): "podrias colocarlo adecuadamente el cuadro debajo del raton ?"
- L12 outcome: the `HoverCard` anchored to the line element was replaced by a single teleported panel positioned from the pointer (`pointerenter`/`pointermove`). It opens 120 ms after entering a marked line, stays put while the pointer moves inside the panel, closes 180 ms after leaving either the line or the panel, and closes immediately on scroll/resize. `hoverPanelStyle` clamps it to the viewport, prefers `top = y + 14`, and flips above the cursor only when there is no room below; the panel's rendered height is measured after mount so the flip decision is exact.
- L13 (user): "Que el panel lateral sea sticky"
- L13 outcome: the scan file-tree card is `lg:sticky lg:top-6 lg:max-h-[calc(100dvh-3rem)]` and its `CardContent` becomes a `min-h-0 flex-1 overflow-y-auto` region, so the tree scrolls on its own while the source keeps scrolling beside it.
- L14 (user): "Add a option to clear old scans"
- L14 decision: "old" means every finished run except the newest COMPLETED one, because that is the run the repository page and inventory show; QUEUED/RUNNING runs are never touched. Each removed run takes its findings, inventory listing and stored source with it.
- L14 outcome: `CodeAnalysisService.deleteOld` + `DELETE /api/code-repositories/{id}/code-analysis/old` return `{deleted}`; `store.clearOldCodeAnalyses`, `oldScanCount` and the Analyses tab's `clear-old-scans` button (disabled at zero) open a `ConfirmDeleteDialog` and refresh the insights. `ConfirmDeleteDialog` gained `confirm-delete-dialog`/`confirm-delete-cancel`/`confirm-delete-action` test ids. Backend: `clearOldCodeAnalysesKeepsLatestCompletedRunAndItsFindings`; e2e: "clearing old scans keeps the latest completed analysis".
- L15 (user): "En la pestaña \"Files\" que salga en 2 bloques, con los ficheros y la preview del contenido no quiero otra pestaña para eso"
- L15 decision: the preview reuses the stored source of the latest completed run; only files with findings have stored content, so only those rows are selectable, exactly like the tree does today. The standalone `/file` page stays because the findings page deep-links into it, but the Files tab no longer navigates away.
- L15 outcome: the hover/pointer logic and highlighted code moved out of `CodeFileView.vue` into `CodeFileSource.vue`, used by both the page and the new Files-tab preview. `CodeRepositoryDetailView.vue` now holds `selectedFilePath`/`selectedFile` and loads the content on tree click; the tab is a two-column grid (tree + filter on the left, preview card on the right) with `filePreviewTitle`/`filePreviewEmpty` i18n. The e2e test now asserts the inline preview and hover instead of a route change.
- L16 (user): asked to make the blocks collapsible, then clarified it meant the top Latest Analysis/Languages cards, and to resize the two Files columns by dragging the divider.
- L16 outcome: the summary and languages cards use `Collapsible` with chevron triggers (`summary-block-toggle`, `languages-block-toggle`); collapsing was removed from the Files blocks because it does not apply there. The Files split uses a `--files-tree-width` CSS variable, a `role="separator"` handle (pointer drag, arrow/Home/End keys) clamped to a 200 px tree and 320 px preview minimum, and `files-block` keeps its width across the drag.
- L17 (user): "Que cuando este un fichero abierto en files salga marcado para que se sepa bien que ese fichero es el actualmente seleccionado"
- L17 outcome: `CodeFileTree`/`CodeFileTreeNode` accept `activePath`; the selected row gets `aria-current="true"`, a primary tinted background/ring and primary text, and the eye marker stays for every openable file.
- L18 (user): "Ajusta los bordes del bloque de files que parezca casi como un editor de codigo pero simplemente en modo vista"
- L18 outcome: the Files tab is one editor-like frame (`files-editor`): explorer pane with header/filter/tree/footer, a thin resizer, and an editor pane with a tab-like path bar, a flush borderless `CodeFileSource` (`plain` prop), and a status bar with language, lines and "View only".
- L19 (user): "Haz algo para que al hacer click sobre un problema, se muestre el hint del problema y se pueda copiar facilmente o cosas similares"
- L19 outcome: in `CodeFileSource`, clicking a marked line pins its findings panel (`data-pinned`, highlighted line); it survives the pointer leaving, closes on a second click, Escape, outside click, scroll or resize, and has a close button. Each finding has a copy button (`file-source-copy-<id>`) that copies `ruleId (severity) path:start-end` plus the message with `useClipboard`, showing a check for 1.6 s. Hover behaviour is unchanged when nothing is pinned.
- L20 (user): "Al hacer scroll la tarjeta desaparece"
- L20 outcome: a pinned hint no longer closes on scroll or resize; it repositions itself under its line from the line's bounding rect, so it stays readable while the code moves. An unpinned hover still closes on scroll.
- L21 (user): "Repasar los estilos de esos bloques, tiene la X sobre el scroll o cosas similares o por ejemplo me gustaria poder redimensionarlo cuando esta fijo"
- L21 outcome: the hint panel is now a flex column. When pinned it has its own header (findings label + close button) instead of an absolutely positioned X over the scroll area, the findings list is the flex-1 scroll region with extra bottom padding, and a `MoveDiagonal2` grip at the bottom-right resizes it. `panelWidth`/`panelHeight` are clamped (260–640 px wide, 140 px to the viewport height), the style keeps the panel inside the viewport, and the size resets when it closes. e2e drags the grip and asserts the panel grows.
- L22 (user): "Cuando hago scroll el bloque se mueve un poco se cambia el lugar"
- L22 outcome: a pinned hint no longer repositions on scroll at all (the previous follow-the-line behaviour caused the drift); it stays fixed where it was opened while the code scrolls, and only an unpinned hover closes. e2e asserts the panel's x/y are unchanged after scrolling the code block.
- L23 (user): "Osea me parecia bien como estaba antes pero el problema es que se movia un pelin al hacer scroll ... tal vez lo mejor es que en lugar de quedarse flotante salga como un hint en la parte inferior con el detalle"
- L23 outcome: clicking a marked line no longer pins the floating card; it opens a docked detail panel at the bottom (`file-source-dock`, max-w-3xl, centered). The dock has a draggable header (`GripHorizontal`, resizes height between 120 px and the viewport), a line-range label, a close button, and a scrollable list of findings each with its copy button. It stays in place while the code scrolls and closes on Escape, outside click, the X, or a second click on the same line. The hover tooltip remains floating and closes on scroll as before.
