# Auth redesign: stateless JWT cookies, refresh rotation and scoped MCP API keys

Branch: main | Delivery: work units | Tests: `mvn test` (backend), `npm test` (frontend)

## Specs

- **S1. Login sin sesión de servidor.** `POST /api/auth/login { username, password, rememberMe }` emite un access token y un refresh token en cookies HttpOnly. No se crea ninguna sesión JWT en servidor; la única fila es la del refresh token.
- **S2. Cookie del access token.** JWT de 15 minutos en `__Host-tc_access`, con `HttpOnly; Secure; SameSite=Strict; Path=/`. La SPA nunca lee el token desde JavaScript: no se usa `localStorage` para credenciales.
- **S3. Refresh rotativo con `jtid`.** Cada refresh token lleva un `jtid` estable por dispositivo. `POST /api/auth/refresh` rota el token y conserva el `jtid`. Reutilizar un refresh ya rotado revoca toda la familia.
- **S4. Política de expiración.** Con "recordarme": cookie persistente de 30 días absolutos y 7 días de inactividad. Sin "recordarme": cookie de sesión y 12 horas absolutas. El `Max-Age` de cada rotación es el tiempo restante hasta el tope absoluto, nunca 30 días otra vez.
- **S5. Revocación.** `POST /api/auth/logout` revoca la familia y borra cookies. Un usuario puede revocar sus otras sesiones. `sessionEpoch` invalida todos los access tokens de un usuario.
- **S6. CSRF.** Con transporte en cookie: `SameSite=Strict` más validación de `Origin`/`Referer` en métodos que mutan. No se acepta una petición mutante sin origen válido.
- **S7. API keys como PAT.** Los scopes los elige el usuario al crear la key, sin default, validados contra el catálogo: `mcp:read`, `mcp:scan`, `mcp:triage`, `mcp:schedule`. Todas las API keys existentes se eliminan en la migración y se reemiten.
- **S8. API keys solo para MCP.** Una API key autentica únicamente en `/api/mcp`. El REST usa la cookie JWT. El permiso efectivo de una key es la intersección de sus scopes con lo que permite el rol de su dueño.
- **S9. MCP con la extensión Quarkus.** `io.quarkiverse.mcp:quarkus-mcp-server-http` con `quarkus.mcp.server.http.root-path=/api/mcp`. Las 14 tools pasan a `@Tool`/`@ToolArg` conservando sus nombres y sus servicios de dominio.
- **S10. Filtro Vert.x para MCP.** La ruta MCP no pasa por `SessionFilter` (JAX-RS): un `RouteFilter` de Vert.x valida API key, scopes y actor, y devuelve el mismo 401 JSON.
- **S11. Espera de scan no bloqueante.** `trigger_image_scan` devuelve `{ jobIds, status: "QUEUED" }`. `wait_for_scan` usa `Uni` con polling no bloqueante, timeout y cancelación; nunca `Thread.sleep`.
- **S12. OIDC.** Se mantiene el flujo `web-app` de Quarkus. El callback deja de crear la sesión de aplicación y pasa a emitir las cookies access/refresh; se acepta la sesión transitoria del baile OIDC. El logout debe poder cerrar también la sesión del IdP (RP-initiated logout).
- **S13. Tests.** Filtro Vert.x con mocks; protocolo MCP con `McpAssured`; integración con SQLite o Postgres en CI; e2e del chat contra `/api/mcp`.
- **S14. Native.** El build native compila y el endpoint MCP responde.

## Tasks

- T1 (S1-S4): done. Flyway V7 (postgresql + sqlite) creates `sessions` and `api_keys.scopes` and deletes existing keys; `UserSession` entity; `ApiKey.scopes`; `SqliteV7MigrationTest`.
- T2 (S2-S6): done. `SessionService` (rotation, reuse detection, idle/absolute expiry, revoke), `AuthService` access JWT with `jti` and cookie builders, `AuthResource` login/refresh/logout/sessions endpoints, `SessionFilter` reads the access cookie and validates Origin for unsafe methods, OIDC callback mints the new cookies. Frontend refreshes once on 401 and retries.
- T3 (S7-S8): done. `ApiScope` catalog; PAT-style keys with user-chosen scopes; admin-only scopes require an admin owner; `SessionFilter` enforces REST scopes and exposes them as roles; `McpTools` enforces MCP scopes; API key management is per-user with admin oversight; UI scope selector.
- T4 (S9-S10): done. `quarkus-mcp-server-http` at `/api/mcp`, 14 declarative `@Tool` methods over `McpToolService`, `McpAuthFilter` (Vert.x) with API key or access-JWT cookie, `McpIdentityRegistry` keyed by the MCP session, and the frontend migrated to `@ai-sdk/mcp`.
- T5 (S11): done. Long-running tools return `Uni` and run on the worker pool; the polling loop keeps its bounded timeout.
- T6 (S12): done. OIDC web-app kept; callback mints JWT/refresh; RP-initiated logout configured (`quarkus.oidc.logout.path`).
- T7 (S13-S14): partial. Remember-me checkbox and AccountView session management done; e2e and native build pending (need a full stack / GraalVM).

## Log

- L1 (user): "El REST deberia usar JWT lo de la sesion no deberia existir"
- L2 (user): "cero cookies pero a la hora de almacenar el JWT se almacena como cookie en lugar del localStorage"
- L3 (user): "Access corto + refresh rotativo"
- L4 (user): "podemos usar un jtid unico por cada token generado, que se mantenga entre tokens y que identifiquen una sesion?"
- L5 (user): "Ambos" (30 días absolutos + 7 días de inactividad)
- L6 (user): "Las API keys son como PAT, y el usuario elige los scopes"
- L7 (user): "Se eliminan todas las api keys existentes"
- L8 (user): "como ODD"
- L9 (user): "Opcion A" (mantener el flujo OIDC web-app)
