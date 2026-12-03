# FurniStore developer commands (Linux/macOS/CI). Windows: use ./dev.ps1 with the same targets.

SHELL := /bin/sh
COMPOSE := docker compose --env-file .env -f infra/docker-compose/compose.yaml
GRADLE := ./backend/gradlew -p backend
SERVICES := api-gateway tenant-service catalog-service inventory-service billing-service

.DEFAULT_GOAL := help
.PHONY: help env up down reset ps logs build test check run sbom depcheck clean require-env

help: ## Show this help
	@awk 'BEGIN {FS = ":.*## "} /^[a-z-]+:.*## / {printf "  %-10s %s\n", $$1, $$2}' $(MAKEFILE_LIST)
	@echo "  run        Run one service: make run SVC=tenant-service"

env: ## Create .env from .env.example with random local secrets (never overwrites)
	@if [ -f .env ]; then echo ".env already exists; not overwriting."; else \
	  awk '{ while (index($$0, "__GENERATE__")) { cmd = "openssl rand -base64 24 | tr -d \"+/=\n\""; cmd | getline s; close(cmd); sub(/__GENERATE__/, "Fs9-" s) } print }' .env.example > .env; \
	  chmod 600 .env; echo "Created .env with random local secrets."; fi

require-env:
	@test -f .env || (echo ".env not found. Run 'make env' first." && exit 1)

up: require-env ## Start the local stack in the background
	$(COMPOSE) up -d --wait --remove-orphans
	$(COMPOSE) run --rm minio-init

down: require-env ## Stop the stack (keeps data)
	$(COMPOSE) down

reset: require-env ## Stop the stack and DELETE its volumes
	$(COMPOSE) down --volumes

ps: require-env ## Show stack status
	$(COMPOSE) ps

logs: require-env ## Follow stack logs (optional SVC=keycloak)
	$(COMPOSE) logs -f $(SVC)

build: ## Compile and assemble all backend projects (no tests)
	$(GRADLE) assemble

test: ## Unit tests (no Docker needed)
	$(GRADLE) test

check: ## Unit + Testcontainers integration tests + coverage gate (needs Docker)
	$(GRADLE) check

run: ## Run one service locally (SVC=tenant-service)
	@case " $(SERVICES) " in *" $(SVC) "*) ;; *) echo "Usage: make run SVC=<$(SERVICES)>"; exit 1;; esac
	$(GRADLE) :$(SVC):bootRun

sbom: ## Generate the CycloneDX SBOM (backend/build/reports/cyclonedx)
	$(GRADLE) cyclonedxBom

depcheck: ## OWASP Dependency-Check (needs NVD_API_KEY in the environment)
	@test -n "$$NVD_API_KEY" || (echo "Set NVD_API_KEY first: read -rs NVD_API_KEY && export NVD_API_KEY" && exit 1)
	$(GRADLE) --no-configuration-cache --no-parallel dependencyCheckAggregate

clean: ## Delete backend build outputs
	$(GRADLE) clean
