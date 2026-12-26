<!-- GENERATED FILE — never hand-edit. Rendered from this epic's ledger (status.json, resume_anchor.md, queue/*.json) by `orchestrator regenerate-view --slug cui-http-3-4-gateway-contract`. On a merge conflict in this file, do not merge it by hand: merge the source files, run `orchestrator regenerate-view --slug cui-http-3-4-gateway-contract`, and `git add` the result. -->

# Queue view: cui-http 3.4: the canonical-path and header contract a gateway needs

## START HERE

**Resume anchor**: 2026-12-27: PLAN-01 to PLAN-06 LANDED and archived. PLAN-07 (ping answers UNKNOWN for a host the JDK refuses, a limit for the blocking test calls, two passages of the upgrade notes) is EMITTED, row still staged until the operator confirms it runs: /land-spec .plan/orchestrator/cui-http-3-4-gateway-contract/plans/PLAN-07-ping-unknown.md. The ledger is landed up to pull request 344 (d9e6cbc), main holds the current spec. No Open Defect, no open question. NEXT: on the operator's word, transition PLAN-07 to running; when its landing message arrives, analyze, then land. After PLAN-07 landed: the operator dismisses code-scanning alerts 98 and 103 and cuts 3.4 with the release skill; tell the API Sheriff epic quality-report-2026-12 to un-park its PLAN-09, tell Token-Sheriff, then close the epic.
**Phase**: orchestrating
**Archived**: 6 rows in queue/archive/, 6 files in plans/archive/ and 1 charters in workstreams/archive/
**Queue** (staged, in order):
1. PLAN-07 (WS-01)

## Ordered Queue

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| 1 | PLAN-07 | WS-01 | staged | cui-http-core/src/main/java/de/cuioss/http/client/HttpLogMessages.java; cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java; cui-http-core/src/test/java/de/cuioss/http/client/; doc/LogMessages.adoc; doc/client-handlers-readme.adoc; doc/upgrade-notes.adoc | runbook |
