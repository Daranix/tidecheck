# Code Repository Onboarding: Name Autofill, Connectivity Probe, Branch Selector

Branch: main · Delivery: single PR (local commits) · Test runners: `npm run test:unit` (vitest), `npx playwright test`, `mvn -B test`

## Specs

S1. When the user types or pastes a Git URL in the add form, the **Name** field is filled with the
repository name derived from that URL (last path segment, `.git` stripped). The fill only happens
while the field still holds the auto-suggested value or is empty: a name the user has hand-edited is
never overwritten. The name remains editable. Editing an existing code repository does not autofill.

S2. The form offers a **Check connection** button (`POST /api/code-repositories/connectivity`).
The user must be able to verify the remote is reachable *before* saving the repository.

S3. The probe is a query, not a failure: a remote that is not reachable answers `200` with
`reachable: false` and git's own diagnostic in `message`. Only a syntactically invalid URL answers
`400`. The UI shows the git message verbatim so the user can act on it.

S4. A reachable probe returns `defaultBranch` and the list of remote branch names. The form then:
- offers the branches in a dropdown instead of a free-text input, so the repository cannot be saved
  against a branch that does not exist;
- preselects `defaultBranch` when the current value is not among the advertised branches;
- keeps a hand-typed branch as an extra option when no probe has run.

S5. Changing the Git URL discards the previous probe result (status, message, branches). Stale
branches from another remote must never be shown.

S6. The default branch is still `main` when no probe has run; branch discovery is an explicit user
action, not an implicit step of saving.

S7. The probe never prompts for credentials interactively (`GIT_TERMINAL_PROMPT=0`) and reuses the
stored credential **only** when the entered URL equals the existing repository's `gitUrl`, so the
token is never sent to a different host. It is bounded by
`tidecheck.code-analysis.remote-timeout` (default `PT30S`) so the button fails fast.

## Tasks

| ID | Spec | Route | Status | Evidence |
|----|------|-------|--------|----------|
| T1 | S7 | inline | done | `GitProcesses` (shared git env + failure formatting); `GitSourceCheckout` delegates to it |
| T2 | S3 | inline | done | `GitRemoteInspector` + `GitRemoteInspectorTest` (7 tests, GREEN) |
| T3 | S2, S3, S7 | inline | done | `CodeRepositoryService.checkConnectivity`/`resolveProbeCredential`; `POST /api/code-repositories/connectivity` |
| T4 | S5, S7 | inline | done | `application.properties` `remote-timeout=PT30S` |
| T5 | S1 | inline | done | `lib/gitUrl.ts` + `git-url.spec.ts` (5 tests, GREEN) |
| T6 | S2, S3, S4, S5 | inline | done | `CodeRepositoryFormSheet.vue` probe UI; `code-repository-form.spec.ts` (4 tests, GREEN) |
| T7 | S4 | inline | done | branch `Select` fed by probe, free-text fallback when no branches known |
| T8 | S2 | inline | done | e2e `workflows.spec.ts` (name autofill + check connection + branch select) |
| T9 | S3, S4 | inline | done | `docs/configuration.md` connectivity section; `ApiIntegrationTest` schema assertions |
| T10 | — | inline | done | `CodeAnalysisService` executor is instance-scoped with `@PreDestroy` (`shutdownNow`), so a stop interrupts in-flight analyses and marks them FAILED instead of leaving them RUNNING |

Verification: `vue-tsc --noEmit` clean, 114 vitest, 19 playwright, backend `mvn -B test` green.

## Log

L1. User request (verbatim): "tener una manera boton para comprobar la conectividad antes de
agregar el repositorio" and "un desplegable para poder elegir las ramas"; name auto-filled from the
Git URL.

L2. Decision: the probe returns 200 on an unreachable remote instead of 4xx, because connectivity is
a query about the remote, not a client error. Only an invalid URL is a 400.

L3. Decision: the stored credential is reused only on an exact `gitUrl` match. Sending it to any other
URL would leak the token via HTTP Basic.

L4. Defect found while verifying the e2e flow: the sheet had no scrollable region, so the extra probe
row pushed the submit button outside the viewport and the form could not be submitted at
1280×720. Fixed with the repo's existing pattern (`min-h-0 flex-1 overflow-y-auto` on the scrolling
group, footer pinned).

L5. `CodeAnalysisService` ran analyses on a `static final` virtual-thread executor that nothing shut
down. Production impact: a deploy killed in-flight analyses and left their jobs `RUNNING` forever.
Dev impact: threads survived a hot reload against the previous classloader. Corrected an earlier
misdiagnosis: virtual threads are unbounded, so this never caused "worker-pool exhaustion"; the
observed 503 was the dev-mode reload window. Now instance-scoped with `@PreDestroy`.
