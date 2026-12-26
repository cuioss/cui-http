<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug cui-http-3-4-gateway-contract`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug cui-http-3-4-gateway-contract`, and `git add` the result. -->

# Queue view: cui-http 3.4: the canonical-path and header contract a gateway needs

## START HERE

**Resume anchor**: 2026-12-26: PLAN-01 to PLAN-04 LANDED and archived. PLAN-05 (closeout, six deliverables, the minors of the four landings) is EMITTED, row still staged: the operator starts it with /land-spec .plan/orchestrator/cui-http-3-4-gateway-contract/plans/PLAN-05-closeout.md and confirms. The ledger is landed up to PR 337 (6fff80a). No Open Defect. NEXT: on the operator's confirmation transition PLAN-05 to running; when its landing message arrives, /plan-orchestrator analyze, then land. After PLAN-05 landed: cut 3.4 with the release skill, tell the API Sheriff epic quality-report-2026-12 to un-park its PLAN-09, tell Token-Sheriff, then close the epic.
**Phase**: orchestrating
**Archived**: 4 rows in queue/archive/, 4 files in plans/archive/ and 1 charters in workstreams/archive/
**Queue** (staged, in order):
1. PLAN-05 (WS-01)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-05 | WS-01 | staged | cui-http-core/src/main/java/de/cuioss/http/client/adapter/ETagAwareHttpAdapter.java; cui-http-core/src/main/java/de/cuioss/http/client/adapter/ExchangeFuture.java; cui-http-core/src/main/java/de/cuioss/http/client/adapter/HttpAdapter.java; cui-http-core/src/main/java/de/cuioss/http/client/adapter/ResilientHttpAdapter.java; cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java; cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderFamily.java; cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedResolverConfig.java; cui-http-core/src/main/java/de/cuioss/http/security/config/SecurityConfigurationBuilder.java; cui-http-core/src/main/java/de/cuioss/http/security/data/CanonicalPath.java; cui-http-core/src/main/java/de/cuioss/http/security/pipeline/URLPathValidationPipeline.java; cui-http-core/src/main/java/de/cuioss/http/security/validation/HeaderNameFold.java; cui-http-core/src/main/java/de/cuioss/http/security/validation/PathParameterPolicyStage.java; cui-http-core/src/main/java/de/cuioss/http/security/validation/PatternMatchingStage.java; cui-http-core/src/test/java/de/cuioss/http/client/; cui-http-core/src/test/java/de/cuioss/http/forwarded/; cui-http-core/src/test/java/de/cuioss/http/security/; doc/LogMessages.adoc; doc/client-handlers-readme.adoc; doc/forwarded-header-resolution.adoc; doc/http-security/configuration.adoc; doc/security-readme.adoc; doc/upgrade-notes.adoc | runbook |
