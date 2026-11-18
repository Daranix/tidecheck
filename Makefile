# Tidecheck developer entry points.
# Run `make help` for the target list. Requires GNU Make, Java 21+, Maven,
# Node 22+ and Docker (Docker also provides Dev Services for `make dev`).

.PHONY: help check secrets secrets-force setup setup-e2e dev dev-backend dev-frontend \
        up down restart ps logs compose-check build build-backend build-frontend \
        build-images native test test-backend test-integration test-frontend test-e2e \
        test-all audit typecheck hash-password clean clean-all

.DEFAULT_GOAL := help

JAVA       ?= java
MVN        ?= mvn
NODE       ?= node
NPM        ?= npm
COMPOSE    ?= docker compose
COMPOSE_FILE ?= docker-compose.example.yml
COMPOSE_CMD  = $(COMPOSE) -f $(COMPOSE_FILE) --env-file .env

BACKEND_IMAGE  ?= tidecheck-backend:local
FRONTEND_IMAGE ?= tidecheck-frontend:local

help:
	@echo Tidecheck - available targets
	@echo.
	@echo   help              Show this list
	@echo   check             Verify that the required tools are installed
	@echo   secrets           Generate .env and backend/.env (local secrets, idempotent)
	@echo   secrets-force     Regenerate secrets and print a new admin password
	@echo   setup             Generate secrets and install frontend dependencies
	@echo   setup-e2e         Install the Chromium binary used by Playwright
	@echo   dev               Start quarkus:dev and Vite (needs Docker for Dev Services)
	@echo   dev-backend       Start only the API on http://localhost:8080
	@echo   dev-frontend      Start only the SPA on http://localhost:5173
	@echo   up                Build and start the full Compose stack
	@echo   down              Stop the Compose stack (keeps the database volume)
	@echo   restart           Recreate the Compose stack
	@echo   ps                Show Compose service status
	@echo   logs              Follow Compose logs
	@echo   compose-check     Validate the Compose file with the generated secrets
	@echo   build             Build backend and frontend from source
	@echo   build-backend     Package the Quarkus application (skip tests)
	@echo   build-frontend    Type-check and build the SPA into frontend/dist
	@echo   build-images      Build the JVM backend and frontend Docker images
	@echo   native            Build the native backend image with Mandrel/GraalVM
	@echo   test              Backend unit tests + frontend typecheck and unit tests
	@echo   test-integration  Backend tests including @QuarkusTest via Dev Services
	@echo   test-e2e          Playwright end-to-end tests
	@echo   test-all          Everything above plus npm audit
	@echo   audit             npm audit --audit-level=high
	@echo   typecheck         vue-tsc --noEmit
	@echo   hash-password     Hash a password: make hash-password PASSWORD='secret'
	@echo   clean             Remove build outputs and test reports
	@echo   clean-all         Also remove frontend/node_modules

check:
	@$(JAVA) -version
	@$(MVN) -v
	@$(NODE) -v
	@$(NPM) -v
	@docker version
	@$(COMPOSE) version

secrets:
	@$(NODE) tools/generate-env.mjs

secrets-force:
	@$(NODE) tools/generate-env.mjs --force

setup: secrets
	cd frontend && $(NPM) ci

setup-e2e:
	cd frontend && $(NPM) exec playwright install chromium

ifneq ($(OS),Windows_NT)
dev: secrets
	@(cd backend && $(MVN) quarkus:dev) & (cd frontend && $(NPM) run dev) & wait
else
dev: secrets
	@start "tidecheck-backend" cmd /k "cd /d backend && $(MVN) quarkus:dev"
	@start "tidecheck-frontend" cmd /k "cd /d frontend && $(NPM) run dev"
endif

dev-backend: secrets
	cd backend && $(MVN) quarkus:dev

dev-frontend:
	cd frontend && $(NPM) run dev

up: secrets
	$(COMPOSE_CMD) up -d --build

down:
	$(COMPOSE_CMD) down

restart:
	$(COMPOSE_CMD) down && $(COMPOSE_CMD) up -d --build

ps:
	$(COMPOSE_CMD) ps

logs:
	$(COMPOSE_CMD) logs -f

compose-check: secrets
	$(COMPOSE_CMD) config --quiet

build: build-backend build-frontend

build-backend:
	cd backend && $(MVN) -B package -DskipTests

build-frontend:
	cd frontend && $(NPM) run build

build-images:
	docker build -f docker/Dockerfile -t $(BACKEND_IMAGE) .
	docker build -f frontend/Dockerfile -t $(FRONTEND_IMAGE) frontend

native:
	cd backend && $(MVN) -B package -Pnative -DskipTests

test: test-backend test-frontend

test-backend:
	cd backend && $(MVN) -B verify

test-integration:
	cd backend && $(MVN) -B verify -Pintegration

test-frontend: typecheck
	cd frontend && $(NPM) run test:unit

test-e2e:
	cd frontend && $(NPM) run test:e2e

test-all: test test-integration test-e2e audit

audit:
	cd frontend && $(NPM) audit --audit-level=high

typecheck:
	cd frontend && $(NPM) run typecheck

hash-password:
	@$(JAVA) tools/HashPassword.java "$(PASSWORD)"

clean:
	@$(NODE) -e "const fs=require('node:fs');for(const p of ['backend/target','frontend/dist','frontend/coverage','frontend/playwright-report','frontend/test-results'])fs.rmSync(p,{recursive:true,force:true});console.log('Build outputs removed')"

clean-all: clean
	@$(NODE) -e "const fs=require('node:fs');fs.rmSync('frontend/node_modules',{recursive:true,force:true});console.log('node_modules removed')"
