<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug cui-http-3-4-gateway-contract`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug cui-http-3-4-gateway-contract`, and `git add` the result. -->

# Queue view: cui-http 3.4: the canonical-path and header contract a gateway needs

## START HERE

**Resume anchor**: 2026-12-26: PLAN-01 to PLAN-05 LANDED and archived; the follow-up pull request 340 is merged (b2cb4c5). PLAN-06 (final cleanup: 19 timing-dependent places C3 to C21 in the client tests, the target text that prints part of a password, the strip recipe in two class Javadocs, residue) is EMITTED on the operator's instruction, row still staged until the operator confirms it runs: /land-spec .plan/orchestrator/cui-http-3-4-gateway-contract/plans/PLAN-06-final-cleanup.md. Its spec was re-cut to b2cb4c5 after the emit; main still holds the older text (pull request 341), and a run reads the copy on main, so the ledger is landed BEFORE the run starts. No Open Defect, no open question. NEXT: /plan-orchestrator land; then the operator starts PLAN-06 and its row goes to running; when its landing message arrives, analyze, then land. After PLAN-06 landed: cut 3.4 with the release skill, tell the API Sheriff epic quality-report-2026-12 to un-park its PLAN-09, tell Token-Sheriff, then close the epic.
**Phase**: orchestrating
**Archived**: 5 rows in queue/archive/, 5 files in plans/archive/ and 1 charters in workstreams/archive/
**Queue** (staged, in order):
1. PLAN-06 (WS-01)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-06 | WS-01 | staged | cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java; cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderFamily.java; cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderResolver.java; cui-http-core/src/test/java/de/cuioss/http/client/; doc/LogMessages.adoc; doc/upgrade-notes.adoc | runbook |
