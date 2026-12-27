# WS-01: Gateway contract for 3.4

epic: cui-http-3-4-gateway-contract

> Charter document for one workstream. Tracked in the `workstreams[]` field of the epic header.

## Charter

The additions `de.cuioss.http.security` and `de.cuioss.http.forwarded` need so that a reverse proxy can route,
authorise and forward on one validated value and stop carrying its own denylists. Closed when both plans have
landed and cui-http 3.4 is released to Maven Central.

## Scope

- In scope: the URL-path pipeline and its stages, `SecurityConfiguration` and presets, the header pipeline,
  the forwarded resolver, the attack databases and generators, the security and upgrade documentation.
- Out of scope: the HTTP client packages, cookie and body pipelines, the benchmarking module, and every change
  in API Sheriff (owned by the API Sheriff epic `quality-report-2026-12`, PLAN-09 there).

## Plans

| Plan | Status | Notes |
|------|--------|-------|
| PLAN-01-canonical-path-contract | shipped | Two-form path result, decoded-input validation, matrix-parameter rejection |
| PLAN-02-header-and-forwarded-hardening | shipped | Header-name folding, header-value pattern stage, unmanaged forwarded family |
| PLAN-07-ping-unknown | shipped | Ping answers `UNKNOWN` for a refused host, limits for blocking test calls, two passages of the upgrade notes |
| PLAN-06-final-cleanup | shipped | Test races in the client tests and the open points of the PLAN-05 landing; the last plan before the release |
| PLAN-05-closeout | shipped | Closeout of the minors of all four landings before the release; also covers the client packages of WS-02, whose charter stays archived |

## Sequencing and Surface Notes

- The two plans share `SecurityDefaults.java`, `PatternMatchingStage.java`, the attack-database directory and
  three documents. With parallelization scope 2 the gate asks before emitting the second; PLAN-01 first is the
  safer order because API Sheriff's HIGH findings depend on it.
- The 3.4 release is cut by the operator with the repository's `release` skill after both plans landed; it is
  not a plan.
