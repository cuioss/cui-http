<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug cui-http-3-4-gateway-contract`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug cui-http-3-4-gateway-contract`, and `git add` the result. -->

# Queue view: cui-http 3.4: the canonical-path and header contract a gateway needs

## START HERE

**Resume anchor**: 2026-12-26: PLAN-01 to PLAN-05 LANDED and archived. PLAN-06 (final cleanup: 21 timing-dependent places in the client tests, the target text that prints part of a password, the strip recipe, residue) is EMITTED on the operator's instruction, row still staged until the operator confirms it runs: /land-spec .plan/orchestrator/cui-http-3-4-gateway-contract/plans/PLAN-06-final-cleanup.md. Pull request 340 (two deadline tests, opened by the PLAN-05 run) was still open at the emit; the PLAN-06 run reads its state first. Ledger landed up to pull request 341 (99b6bd3). No Open Defect. NEXT: on the operator's word, transition PLAN-06 to running; when its landing message arrives, analyze, then land. After PLAN-06 landed and pull request 340 is merged: cut 3.4 with the release skill, tell the API Sheriff epic quality-report-2026-12 to un-park its PLAN-09, tell Token-Sheriff, then close the epic.
**Phase**: orchestrating
**Archived**: 5 rows in queue/archive/, 5 files in plans/archive/ and 1 charters in workstreams/archive/
**Queue** (staged, in order):
1. PLAN-06 (WS-01)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-06 | WS-01 | staged | cui-http-core/src/main/java/de/cuioss/http/client/adapter/HttpAdapter.java; cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java; cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderFamily.java; cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderResolver.java; cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedResolverConfig.java; cui-http-core/src/test/java/de/cuioss/http/client/; doc/LogMessages.adoc; doc/forwarded-header-resolution.adoc; doc/upgrade-notes.adoc | runbook |
