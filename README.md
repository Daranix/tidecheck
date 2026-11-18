# Tidecheck

Container CVE analysis tool. Backend: Quarkus 3.x on Java 21 with PostgreSQL. Frontend: Vue 3, Vue Router, Pinia, Tailwind 4 and shadcn-vue components.

## Repository layout

```
backend/                 Quarkus application, Flyway migrations, auth
frontend/                Vue 3 SPA
tools/HashPassword.java  PBKDF2 hash generator for the bootstrap admin
docker-compose.example.yml  Production-style stack
openspec/changes/tidecheck-mvp/  SDD artifacts
```

## Local development

### Backend

```bash
cd backend
export TIDECHECK_ADMIN_PASSWORD_HASH=$(java ../tools/HashPassword.java 'choose-a-password')
export TIDECHECK_SESSION_SECRET=$(openssl rand -hex 32)
export DATABASE_URL=jdbc:postgresql://localhost:5432/tidecheck
mvn quarkus:dev
```

`TIDECHECK_ADMIN_USERNAME` defaults to `admin`. `TIDECHECK_SECURE_COOKIE` must be `true` when the dashboard is exposed over HTTPS. The API listens on `http://localhost:8080`.

### Frontend

```bash
cd frontend
npm ci
npm run dev
```

Vite proxies `/api` to the backend at `http://localhost:8080`.

### Tests

```bash
cd backend && mvn test
cd frontend && npm run typecheck && npm test
```

### Production stack

```bash
cp docker-compose.example.yml docker-compose.yml
# set POSTGRES_PASSWORD, TIDECHECK_ADMIN_PASSWORD_HASH and TIDECHECK_SESSION_SECRET
docker compose up -d --build
```

The Compose file binds the backend and frontend to loopback only. Terminate TLS at a reverse proxy and set `TIDECHECK_SECURE_COOKIE=true` before exposing the UI.

## Roadmap

The MVP is delivered as stacked work units defined in `openspec/changes/tidecheck-mvp/tasks.md`. Foundation (toolchain, schema, auth, shell and packaging) is implemented; scanner orchestration, REST endpoints, ingestion, tests and release automation follow.
