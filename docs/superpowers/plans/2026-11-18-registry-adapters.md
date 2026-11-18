# Plan: tipado de registros y adaptadores por proveedor

## Objetivo

Exponer los 8 proveedores de registro pedidos (Docker Hub, GHCR, GitLab, Gitea/Forgejo, Generic OCI, Nexus3, Azure Container Registry y Google Artifact Registry) como tipos tipados de extremo a extremo (schema i18n + API + UI) y encapsular la lógica específica de cada proveedor detrás de una interfaz con una implementación por tipo, siguiendo el patrón existente `Scanner` / `ScannerRegistry`.

## Contexto verificado

- `backend/src/main/java/io/tidecheck/domain/Repository.java` define hoy `RepositoryType { REGISTRY, OCI }`.
- `V1__schema.sql` tiene un `CHECK (repository_type in ('REGISTRY','OCI'))`: hace falta una migración V2.
- `RepositoryService.validate()` hace hoy el parseo de URL y el chequeo de credencial en línea; `RepositoryView` expone el tipo como enum.
- `backend/src/main/java/io/tidecheck/scanner/Scanner.java` + `ScannerRegistry.java` son el patrón a replicar: interfaz, `@Singleton` por implementación y un `@ApplicationScoped` registry que inyecta `@Any Instance<T>`.
- Frontend: `frontend/src/api/types.ts` tiene el union `'REGISTRY' | 'OCI'`; `frontend/src/i18n/schema.ts` define `MessageSchema` y `MessageKey` con `StringLeaves`; `RepositoriesView.vue` tiene un `<select>` con dos `<option>` fijas.
- La validación sigue siendo **local** (URL, host y forma de credencial). NO se contacta al registry, NO se descarga nada en runtime y NO se usa Docker socket. Los mensajes de validación del backend permanecen en inglés (son datos de API, no claves i18n).

## Decisiones

- Reemplazar `REGISTRY`/`OCI` por los 8 tipos nuevos. La migración V2 convierte las filas existentes a `GENERIC` antes de cambiar el `CHECK`, porque `GENERIC` cubre cualquier registro OCI-compatible. No se conservan aliases legados.
- `RegistryAdapter.validate` recibe la URL y la credencial **ya desencriptada** y devuelve `Validation(valid, message)`. La desencripción, el fingerprint y la persistencia siguen en `RepositoryService`.
- El registry expone `GET /api/repositories/types` para que el `<select>` derive sus opciones del enum del backend: una sola fuente de verdad, sin duplicar la lista en la vista.
- Los mensajes exitosos se mantienen iguales que hoy (`Configuration OK; credential available` / `Configuration OK; anonymous access`) para no romper el toast existente.

---

## Tarea 1 — Enum y migración (backend)

**Archivos**
- `backend/src/main/java/io/tidecheck/domain/Repository.java`: reemplazar el enum por `DOCKER_HUB, GHCR, GITLAB, GITEA, GENERIC, NEXUS3, AZURE, GAR`.
- `backend/src/main/resources/db/migration/V2__registry_types.sql` (nuevo):
  ```sql
  update repositories set repository_type = 'GENERIC'
   where repository_type in ('REGISTRY', 'OCI');
  alter table repositories drop constraint repositories_repository_type_check;
  alter table repositories add constraint repositories_repository_type_check
      check (repository_type in (
          'DOCKER_HUB', 'GHCR', 'GITLAB', 'GITEA',
          'GENERIC', 'NEXUS3', 'AZURE', 'GAR'));
  ```

**Test**
- `backend/src/test/java/io/tidecheck/mapper/EntityMapperTest.java`: ajustar el fixture si usa `REGISTRY`/`OCI`.
- `mvn -B verify -Pintegration` en `backend/`: Flyway aplica V2 sobre el Postgres de Dev Services y Hibernate valida el schema. Es la prueba de la migración.

**Commit**: `feat(backend): add typed registry provider enum and migration`

---

## Tarea 2 — Interfaz, implementaciones y registry (backend, TDD)

**Archivos nuevos en `backend/src/main/java/io/tidecheck/registry/`**
- `RegistryAdapter.java`:
  ```java
  public interface RegistryAdapter {
      Repository.RepositoryType type();
      Validation validate(String url, String credential);
      record Validation(boolean valid, String message) {}
  }
  ```
- `AbstractRegistryAdapter.java` (package-private, espejo de `AbstractJsonScanner`): `validate` final con URL http/https + host no vacío, `hostMatches(String host)` abstracto, `credentialShape(String credential)` con default "token no vacío" y mensajes de éxito/fracaso centralizados.
- Implementaciones `@Singleton` (8): `DockerHubAdapter`, `GhcrAdapter`, `GitLabAdapter`, `GiteaAdapter`, `GenericAdapter`, `Nexus3Adapter`, `AzureAdapter`, `GoogleArtifactAdapter`. Reglas concretas:
  - `DOCKER_HUB`: host `docker.io`, `index.docker.io` o `registry-1.docker.io`; credencial `usuario:token`.
  - `GHCR`: host `ghcr.io`; token.
  - `GITLAB`: host `registry.gitlab.com` o subdominio `registry.*.gitlab.com` (self-managed); token/JWT.
  - `GITEA`: cualquier host; token.
  - `GENERIC`: cualquier host; token opcional.
  - `NEXUS3`: cualquier host, path que contenga `/repository/`; `usuario:token`.
  - `AZURE`: host `*.azurecr.io`; token/service-principal.
  - `GAR`: host `*-docker.pkg.dev`; token JWT.
- `RegistryAdapters.java`: `@ApplicationScoped`, constructor `@Inject RegistryAdapters(@Any Instance<RegistryAdapter> adapters)`, `Optional<RegistryAdapter> get(RepositoryType)` y `List<RepositoryType> types()` ordenado por `RepositoryType.values()`.

**Test (primero)**: `backend/src/test/java/io/tidecheck/registry/RegistryAdapterTest.java`
- Test parametrizado por proveedor: URL válida + credencial válida → `valid=true`; host incorrecto → `valid=false`; credencial con formato inválido → `valid=false`; sin credencial → `valid=true` con mensaje anonymous.
- `RegistryAdaptersTest.java`: `types()` devuelve exactamente los 8 valores y `get()` resuelve cada uno.

**Verificación**: `cd backend && mvn -B test -Dtest='RegistryAdapterTest,RegistryAdaptersTest'`

**Commit**: `feat(backend): add one registry adapter per provider`

---

## Tarea 3 — Cableado del servicio y endpoint de tipos (backend)

**Archivos**
- `backend/src/main/java/io/tidecheck/repository/RepositoryService.java`: inyectar `RegistryAdapters`; `validate()` delega en `adapters.get(repository.repositoryType).orElseThrow().validate(url, credentialDesencriptada)`. Mantener decrypt+fingerprint y el `ValidationView` actual. Usar `new String(bytes, UTF_8)` para la credencial.
- `backend/src/main/java/io/tidecheck/api/RepositoryResource.java`: inyectar `RegistryAdapters` y agregar:
  ```java
  @GET
  @Path("/types")
  public List<Repository.RepositoryType> types() { return registryAdapters.types(); }
  ```
- `backend/src/main/java/io/tidecheck/mapper/EntityMapper.java`: sin cambios (MapStruct ya propaga el enum).

**Test**
- `ApiIntegrationTest`: agregar `registryTypesAreExposed` (con cookie de sesión) esperando los 8 valores JSON, y extender el test de creación/validación para un tipo no-GENERIC.
- `mvn -B verify -Pintegration` en `backend/`.

**Commit**: `feat(backend): delegate repository validation to registry adapters`

---

## Tarea 4 — Schema i18n y tipos en el cliente (frontend)

**Archivos**
- `frontend/src/api/types.ts`: `export type RepositoryType = 'DOCKER_HUB' | 'GHCR' | 'GITLAB' | 'GITEA' | 'GENERIC' | 'NEXUS3' | 'AZURE' | 'GAR'`; usarlo en `RepositoryView.repositoryType` y `RepositoryInput.repositoryType`.
- `frontend/src/i18n/schema.ts`: en `repositories`, quitar `registry` y `oci`, agregar:
  ```ts
  types: {
    DOCKER_HUB: string; GHCR: string; GITLAB: string; GITEA: string;
    GENERIC: string; NEXUS3: string; AZURE: string; GAR: string
  }
  ```
- `frontend/src/i18n/locales/en.ts` / `es.ts`: labels correspondientes ("Docker Hub", "GitHub Container Registry", "GitLab Container Registry", "Gitea / Forgejo", "Generic OCI registry", "Sonatype Nexus3", "Azure Container Registry", "Google Artifact Registry" / equivalentes en español).
- `frontend/src/stores/repositories.ts`: `types = shallowRef<RepositoryType[]>([])`, `loadTypes()` vía `apiFetch<RepositoryType[]>('/repositories/types')`, exportar en el store.
- `frontend/tests/unit/i18n.spec.ts`: agregar clave válida `repositories.types.GHCR` y `@ts-expect-error` para `repositories.types.NOPE`; verificar label en ambos locales.
- `frontend/tests/unit/stores.spec.ts`: mockear `/repositories/types` y afirmar que `loadTypes()` puebla el array; ajustar cualquier fixture con `'REGISTRY'`.

**Verificación**: `cd frontend && npm run typecheck && npm run test:unit`

**Commit**: `feat(frontend): type registry providers in i18n schema and API types`

---

## Tarea 5 — Selector dinámico en la UI (frontend)

**Archivos**
- `frontend/src/views/RepositoriesView.vue`:
  - importar `RepositoryType` y estado inicial `shallowRef<RepositoryType>('GENERIC')`.
  - `onMounted(() => { void repositories.load(); void repositories.loadTypes() })`.
  - `<select>` con `<option v-for="type in repositories.types" :key="type" :value="type">{{ t(`repositories.types.${type}`) }}</option>`.
  - agregar columna "Tipo" en la tabla con `t(\`repositories.types.${repository.repositoryType}\`)`.
  - Si el backend devuelve un tipo desconocido, mostrar `repository.repositoryType` como fallback (evita clave i18n inexistente).
- `frontend/tests/e2e/workflows.spec.ts`: actualizar el paso de creación de repositorio para elegir `Docker Hub` y afirmar que la tabla muestra el tipo.

**Verificación**: `cd frontend && npm run typecheck && npm run test:unit && npm run build && npm run test:e2e`

**Commit**: `feat(frontend): render registry provider options from the API`

---

## Tarea 6 — Documentación y verificación final

**Archivos**
- `README.md`: listar los 8 proveedores soportados; corregir `27 unit tests` → `34 unit tests + 4 integration tests (mvn verify -Pintegration)`.
- `openspec/changes/tidecheck-mvp/tasks.md:71`: corregir el mismo recuento.
- `docs/configuration.md`: tabla corta de proveedores y forma de credencial esperada.

**Verificación final (toda desde la raíz)**
```sh
cd backend && mvn -B verify -Pintegration
cd ../frontend && npm run typecheck && npm run test:unit && npm run build && npm run test:e2e && npm audit --audit-level=high
docker compose -f docker-compose.example.yml config --quiet
```

**Commit**: `docs: document supported registries and integration test counts`

---

## Fuera de alcance (declarado explícitamente)

- Autenticación remota / login real contra los registries (JWT de GitLab, service principal de Azure, etc.): la credencial sigue siendo un string cifrado y la validación es local.
- Cambios en el fetcher de imágenes (`ProcessImageFetcher`): hoy usa referencia + `skopeo` con credencial desencriptada; los adapters solo validan configuración.
- i18n de los mensajes devueltos por `RepositoryService.validate()`.

## Riesgos

- El `CHECK` de V1 tiene nombre autogenerado `repositories_repository_type_check`; si una BD existente lo renombró, V2 falla. Mitigación: la migración se prueba con Dev Services (schema limpio) y se documenta el nombre esperado.
- La plantilla `t(\`repositories.types.${type}\`)` depende de que `MessageKey` acepte el template literal; `vue-tsc` lo valida. Si falla, usar un `Record<RepositoryType, MessageKey>` explícito en `i18n/index.ts`.
