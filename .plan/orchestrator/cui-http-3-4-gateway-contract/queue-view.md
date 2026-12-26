<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug cui-http-3-4-gateway-contract`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug cui-http-3-4-gateway-contract`, and `git add` the result. -->

# Queue view: cui-http 3.4: the canonical-path and header contract a gateway needs

## START HERE

**Resume anchor**: 2026-12-26: PLAN-01 to PLAN-05 LANDED and archived; the follow-up pull request 340 is merged (b2cb4c5). PLAN-06 (final cleanup: test races, target text, strip recipe, residue) is RUNNING through /land-spec (operator-confirmed). The run started from the spec text on main (pull request 341), not from the re-cut text of ledger commit 3550280, which is not landed; at the analysis, expect the older text's extras: C1, C2 and pull request 340 named as precondition, alerts 98 to 102 where 98 and 103 are open, a third strip-recipe place that already links to the full recipe. Nothing is staged. No Open Defect, no open question. NEXT: when the PLAN-06 landing message arrives, /plan-orchestrator analyze slug=cui-http-3-4-gateway-contract, then /plan-orchestrator land. After PLAN-06 landed: cut 3.4 with the release skill, tell the API Sheriff epic quality-report-2026-12 to un-park its PLAN-09, tell Token-Sheriff, then close the epic.
**Phase**: orchestrating
**Archived**: 5 rows in queue/archive/, 5 files in plans/archive/ and 1 charters in workstreams/archive/
**Running**:
- PLAN-06 (WS-01)
**Queue** (staged, in order):
- (empty)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-06 | WS-01 | running | cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java; cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderFamily.java; cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderResolver.java; cui-http-core/src/test/java/de/cuioss/http/client/; doc/LogMessages.adoc; doc/upgrade-notes.adoc | runbook |
