<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug cui-http-3-4-gateway-contract`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug cui-http-3-4-gateway-contract`, and `git add` the result. -->

# Queue view: cui-http 3.4: the canonical-path and header contract a gateway needs

## START HERE

**Resume anchor**: 2026-12-25: PLAN-01 (PR 326, 88990dc), PLAN-03 (PR 327, e7f8093) and PLAN-04 (PR 333, 162c935) LANDED; records under landings/, pairs archived. PLAN-02 (header and forwarded hardening) is RUNNING through /land-spec (operator-confirmed). Nothing is staged. cleanup and condense ran: the narrative is preserved in history.md (generation 1). handle-open: three Open Defects (landings of PLAN-01, PLAN-03, PLAN-04 incomplete, total_tokens unknown) are put to the operator and not yet answered. The ledger since PR 332 is not landed. NEXT: record the operator's answer on the three Open Defects; when the PLAN-02 landing message arrives, /plan-orchestrator analyze slug=cui-http-3-4-gateway-contract, then /plan-orchestrator land. After PLAN-02 landed: cut 3.4 with the release skill, tell the API Sheriff epic quality-report-2026-12 to un-park its PLAN-09, and tell Token-Sheriff that the deadline and the sanitised failure text exist.
**Phase**: orchestrating
**Archived**: 3 rows in queue/archive/, 3 files in plans/archive/ and 1 charters in workstreams/archive/
**Running**:
- PLAN-02 (WS-01)
**Queue** (staged, in order):
- (empty)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-02 | WS-01 | running | cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderNames.java; cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderResolver.java; cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedResolverConfig.java; cui-http-core/src/main/java/de/cuioss/http/security/config/SecurityDefaults.java; cui-http-core/src/main/java/de/cuioss/http/security/pipeline/HTTPHeaderValidationPipeline.java; cui-http-core/src/main/java/de/cuioss/http/security/validation/AllowBlockListStage.java; cui-http-core/src/main/java/de/cuioss/http/security/validation/PatternMatchingStage.java; cui-http-core/src/test/java/de/cuioss/http/forwarded/; cui-http-core/src/test/java/de/cuioss/http/security/database/; cui-http-core/src/test/java/de/cuioss/http/security/generators/header/; cui-http-core/src/test/java/de/cuioss/http/security/pipeline/HTTPHeaderValidationPipelineTest.java; cui-http-core/src/test/java/de/cuioss/http/security/pipeline/HeaderAndContentTypeEnforcementRegressionTest.java; cui-http-core/src/test/java/de/cuioss/http/security/validation/; doc/LogMessages.adoc; doc/forwarded-header-resolution.adoc; doc/security-readme.adoc; doc/upgrade-notes.adoc | runbook |
