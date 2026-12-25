<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug cui-http-3-4-gateway-contract`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug cui-http-3-4-gateway-contract`, and `git add` the result. -->

# Queue view: cui-http 3.4: the canonical-path and header contract a gateway needs

## START HERE

**Resume anchor**: 2026-12-25: PLAN-01 LANDED (PR 326, 88990dc; landings/PLAN-01.md) and PLAN-03 LANDED (PR 327, e7f8093; landings/PLAN-03.md); both pairs archived. PLAN-04 (cancellation through a derived future, test for the redirect-hop cancel) is RUNNING through /land-spec (operator-confirmed). PLAN-02 (header and forwarded hardening) is EMITTED, not yet confirmed started: /land-spec .plan/orchestrator/cui-http-3-4-gateway-contract/plans/PLAN-02-header-and-forwarded-hardening.md. NEXT: record PLAN-02 as running once the operator confirms; when a landing message arrives, /plan-orchestrator analyze slug=cui-http-3-4-gateway-contract. After PLAN-02 and PLAN-04 landed: cut 3.4 with the release skill, tell the API Sheriff epic quality-report-2026-12 to un-park its PLAN-09, and tell Token-Sheriff that the deadline and the sanitised failure text exist.
**Phase**: orchestrating
**Archived**: 2 rows in queue/archive/, 2 files in plans/archive/ and 0 charters in workstreams/archive/
**Running**:
- PLAN-04 (WS-02)
**Queue** (staged, in order):
1. PLAN-02 (WS-01)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-02 | WS-01 | staged | cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderNames.java; cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderResolver.java; cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedResolverConfig.java; cui-http-core/src/main/java/de/cuioss/http/security/config/SecurityDefaults.java; cui-http-core/src/main/java/de/cuioss/http/security/pipeline/HTTPHeaderValidationPipeline.java; cui-http-core/src/main/java/de/cuioss/http/security/validation/AllowBlockListStage.java; cui-http-core/src/main/java/de/cuioss/http/security/validation/PatternMatchingStage.java; cui-http-core/src/test/java/de/cuioss/http/forwarded/; cui-http-core/src/test/java/de/cuioss/http/security/database/; cui-http-core/src/test/java/de/cuioss/http/security/generators/header/; cui-http-core/src/test/java/de/cuioss/http/security/pipeline/HTTPHeaderValidationPipelineTest.java; cui-http-core/src/test/java/de/cuioss/http/security/pipeline/HeaderAndContentTypeEnforcementRegressionTest.java; cui-http-core/src/test/java/de/cuioss/http/security/validation/; doc/LogMessages.adoc; doc/forwarded-header-resolution.adoc; doc/security-readme.adoc; doc/upgrade-notes.adoc | runbook |
| 2 | PLAN-04 | WS-02 | running | cui-http-core/src/main/java/de/cuioss/http/client/adapter/ETagAwareHttpAdapter.java; cui-http-core/src/main/java/de/cuioss/http/client/adapter/HttpAdapter.java; cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java; cui-http-core/src/test/java/de/cuioss/http/client/adapter/; cui-http-core/src/test/java/de/cuioss/http/client/handler/; doc/upgrade-notes.adoc | runbook |
