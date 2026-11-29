# TASK-118 T1 report (Wave 0 RED)

Test status: NOT RUN (orchestrator runs RED)

## Covered
- Anonymous health public, details hidden -> `SecurityAuthorizationIntegrationTest::actuatorHealthIsAnonymousAndHidesDetails` (new)
- Other actuator paths closed -> `SecurityAuthorizationIntegrationTest::otherActuatorEndpointsStayProtected` (new)

## Existing tests modified
None (two methods added to the existing class).

## Skipped as already covered
None.

## Expected RED
- actuatorHealthIsAnonymousAndHidesDetails: 401 (no actuator dependency, path not permitted) instead of 200.
- otherActuatorEndpointsStayProtected: passes already (guard against future wildcard).

## Open questions
None.
