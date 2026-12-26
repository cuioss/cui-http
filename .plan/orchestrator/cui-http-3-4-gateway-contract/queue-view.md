<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug cui-http-3-4-gateway-contract`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug cui-http-3-4-gateway-contract`, and `git add` the result. -->

# Queue view: cui-http 3.4: the canonical-path and header contract a gateway needs

## START HERE

**Resume anchor**: 2026-12-26: PLAN-01 (PR 326), PLAN-02 (PR 336, 36b4ac2), PLAN-03 (PR 327) and PLAN-04 (PR 333) LANDED and archived. On the operator's instruction a closeout is STAGED, not emitted: PLAN-05 (client closeout, WS-02) and PLAN-06 (security and forwarded closeout, WS-01); they share only the appended doc/upgrade-notes.adoc and can run together (scope 2). No Open Defect. The ledger since PR 332 is not landed. NEXT: /plan-orchestrator next slug=cui-http-3-4-gateway-contract to emit PLAN-05 and PLAN-06; /plan-orchestrator land. After both landed: cut 3.4 with the release skill, tell the API Sheriff epic quality-report-2026-12 to un-park its PLAN-09, tell Token-Sheriff, then close the epic.
**Phase**: orchestrating
**Archived**: 4 rows in queue/archive/, 4 files in plans/archive/ and 0 charters in workstreams/archive/
**Queue** (staged, in order):
1. PLAN-05 (WS-02)
2. PLAN-06 (WS-01)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-05 | WS-02 | staged | cui-http-core/src/main/java/de/cuioss/http/client/adapter/ETagAwareHttpAdapter.java; cui-http-core/src/main/java/de/cuioss/http/client/adapter/ExchangeFuture.java; cui-http-core/src/main/java/de/cuioss/http/client/adapter/HttpAdapter.java; cui-http-core/src/main/java/de/cuioss/http/client/adapter/ResilientHttpAdapter.java; cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java; cui-http-core/src/test/java/de/cuioss/http/client/; doc/LogMessages.adoc; doc/client-handlers-readme.adoc; doc/upgrade-notes.adoc | runbook |
| 2 | PLAN-06 | WS-01 | staged | cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderFamily.java; cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedResolverConfig.java; cui-http-core/src/main/java/de/cuioss/http/security/config/SecurityConfigurationBuilder.java; cui-http-core/src/main/java/de/cuioss/http/security/data/CanonicalPath.java; cui-http-core/src/main/java/de/cuioss/http/security/pipeline/URLPathValidationPipeline.java; cui-http-core/src/main/java/de/cuioss/http/security/validation/HeaderNameFold.java; cui-http-core/src/main/java/de/cuioss/http/security/validation/PathParameterPolicyStage.java; cui-http-core/src/main/java/de/cuioss/http/security/validation/PatternMatchingStage.java; cui-http-core/src/test/java/de/cuioss/http/forwarded/; cui-http-core/src/test/java/de/cuioss/http/security/; doc/forwarded-header-resolution.adoc; doc/http-security/configuration.adoc; doc/security-readme.adoc; doc/upgrade-notes.adoc | runbook |
