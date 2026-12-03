# Code quality remediation, phase 2

Branch: main | Test runner: `mvn test` (backend), `npm test` (frontend) | Delivery: work-unit commits

## Specs

- S1. Add MSW and @faker-js/faker to the frontend test stack and use them in an existing unit test.
- S2. Add SpotBugs to the backend build as a report-only gate (no build failure until a threshold is agreed).
- S3. Add SmallRye Fault Tolerance to the registry HTTP client with an explicit retry/timeout policy.
- S4. Migrate the MCP server to the Quarkus MCP Server extension (`@Tool`/`@ToolArg`), keeping the existing tool names and domain services.
- S5. Use Mutiny for the MCP scan wait instead of blocking sleeps.
- S6. Evaluate `@modelcontextprotocol/sdk` for the frontend MCP client and `@intlify/unplugin-vue-i18n` for the i18n build; adopt only if they fit without losing type safety.
- S7. Do not add TanStack Query (explicitly excluded by the user).

## Tasks

- T1 (S1): done. msw 3 + @faker-js/faker installed; `tests/unit/api-client.spec.ts` migrated to MSW handlers and faker fixtures.
- T2 (S2): done, report-only. SpotBugs 4.9.3.0 lives in the `spotbugs` profile because the installed JDK 25 is not readable by SpotBugs; run `mvn -Pspotbugs spotbugs:check` on a supported JDK.
- T3 (S3): done. `RegistryHttpClient` owns the shared client with `@Retry(maxRetries = 2, retryOn = IOException)` and `@Timeout(20s)`; `RegistryCatalogService` delegates to it and `RegistryHttpClientTest` covers a real local HTTP round trip.
- T4 (S4, S5): blocked. The MCP HTTP transport is a Vert.x route (`quarkus.mcp.server.http.root-path=/api/mcp` keeps the path), but `SessionFilter` is a JAX-RS `ContainerRequestFilter` and does not run for it. Migrating requires a Vert.x-level auth filter (session cookie + API key) and integration tests that are excluded in this environment (they need Postgres). Not doing an unverifiable security change.
- T5 (S6): evaluated. `@intlify/unplugin-vue-i18n` compiles JSON/YAML/SFC resources, not the TypeScript locale modules this project uses, so it would add a build plugin with no effect unless the locales move to JSON (losing `satisfies MessageSchema`). `@modelcontextprotocol/sdk` would replace a 177-line client that already handles progress; deferred with T4.
- T6 (S7): TanStack Query not added, as requested.

## Verification

- Backend: 196 tests green.
- Frontend: 133 tests green, `vue-tsc` and ESLint clean.

## Log

- L1 (user): "Si adelante con eso excepto lo de TanStack"
