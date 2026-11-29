# TASK-118: Docker healthcheck via Spring Boot Actuator `/actuator/health`

Status: DONE 2026-11-29 (uncommitted). RED 401 -> GREEN `SecurityAuthorizationIntegrationTest` 8/8. Not run: full suites, Docker image build, VPS. Memory version: 105. Branch `feature/actuator-health` (create from `main`). Baseline commit: `fc4c727` (dirty: none).

## User instruction (2026-11-29)
"Siapkan task untuk delegasikan ke worker." Replace the Docker healthcheck on `/v3/api-docs` with Actuator `/actuator/health`, which also checks the Postgres connection (DB down -> DOWN, 503). No new controller.

Root cause (proven on VPS 2026-11-29): container `cashier-saas-app-1` unhealthy since start (FailingStreak 5929, each probe ~0.2 s, exit 1, empty output). In-container probe `GET /v3/api-docs` -> `HTTP/1.1 404` (silent: `GlobalExceptionHandler.handleMissingEndpoint` does not log). VPS compose does not override the app healthcheck or springdoc, so springdoc 3.1.0 does not serve `/v3/api-docs` on Boot 4.1.1 in the deployed image. Swagger being broken is a separate issue, out of scope here.

## Global rules (every worker)
- Reports: `reports/TASK-118-<id>.md`.
- No migration.
- Reuse: Spring Boot Actuator (version from the Boot parent, no `<version>` tag); existing `SecurityAuthorizationIntegrationTest` (MockMvc + `springSecurity()`, Testcontainers Postgres via `AbstractPostgresIntegrationTest`). No new test class, no new production class.
- Out of scope: `/v3/api-docs`/Swagger exposure, liveness/readiness groups, Prometheus/metrics, `docker-compose.yml` (`ai-services` keeps `depends_on: backend: service_started`), `deploy.yml` (reads Docker `healthy`, changes by itself), `RateLimitFilter` (limits only `/api` paths, covered by `RateLimitFilterTest`).

## Orchestrator design decisions (reversible, user may override)
- D1 Expose only `health`: `management.endpoints.web.exposure.include=health`. Every other actuator path stays unexposed and falls to `anyRequest().authenticated()` (401 anonymous).
- D2 `management.endpoint.health.show-details=never`: anonymous body is exactly `{"status":"UP"}` / `{"status":"DOWN"}`, no `components`, no DB name/version.
- D3 Security: one line `.requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()` next to the other `permitAll` lines (before `/api/v1/platform/**`). GET only; exact path, no `/actuator/**` wildcard.
- D4 Dockerfile `HEALTHCHECK` keeps its interval/timeout/start-period/retries and the bash `/dev/tcp` probe; only the request path changes to `/actuator/health`. DOWN returns 503, so the existing `grep -q " 200 "` already marks it unhealthy.

## Wave 0 — RED (`test-worker`, before any production code)
Reserved:
- `src/test/java/org/lite/project/cashiersaas/integration/security/SecurityAuthorizationIntegrationTest.java`
Do: add the test cases below to this class (same style as `publicPlanCatalogIsAnonymousGetOnlyWhileOtherPublicPathsStayProtected`). Do not touch other tests.

## Wave 1 — GREEN (after RED is confirmed; never edit the Wave 0 test)

### J1 — actuator health (`java-worker`)
Reserved:
- `pom.xml`
- `src/main/resources/application.properties`
- `src/main/java/org/lite/project/cashiersaas/configuration/SecurityConfiguration.java`
- `Dockerfile`
Do:
- `pom.xml`: add `org.springframework.boot:spring-boot-starter-actuator` (no version) next to the other starters.
- `application.properties`: add the two properties of D1/D2.
- `SecurityConfiguration.java`: add the D3 matcher.
- `Dockerfile` line 26: `GET /v3/api-docs` -> `GET /actuator/health` (D4).
Acceptance:
- `mvnw.cmd -q -B compile` exit 0.
- Wave 0 tests pass; the other `SecurityAuthorizationIntegrationTest` tests still pass.
- Diff only in the 4 reserved files.

## Test cases (TDD - written and RED before any production code)
- Anonymous health is public and hides details: `GET /actuator/health` without token -> 200, JSON `$.status == "UP"`, `$.components` does not exist (`SecurityAuthorizationIntegrationTest::actuatorHealthIsAnonymousAndHidesDetails`, new).
- Other actuator paths stay closed: `GET /actuator/env` and `GET /actuator/info` without token -> 401 (`SecurityAuthorizationIntegrationTest::otherActuatorEndpointsStayProtected`, new; already passes before GREEN, guards D1/D3 against a future wildcard).
- RED evidence (orchestrator): `mvnw.cmd -B -Pintegration-tests -Dtest=SecurityAuthorizationIntegrationTest -Dsurefire.failIfNoSpecifiedTests=false test` -> `actuatorHealthIsAnonymousAndHidesDetails` fails with 401 (no actuator, path not permitted). Needs Docker Desktop.
- GREEN evidence (orchestrator): same command -> all tests in the class pass.
- Manual (optional, user): `docker compose up -d --build backend` -> `docker inspect --format '{{.State.Health.Status}}'` = `healthy`; stop postgres -> becomes `unhealthy`.
