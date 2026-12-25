# Epic: cui-http 3.4: the canonical-path and header contract a gateway needs

slug: cui-http-3-4-gateway-contract

> Hand-written narrative for one epic under `.plan/orchestrator/cui-http-3-4-gateway-contract/`. The ledger
> JSON files and `resume_anchor.md` are the machine authority; START HERE and the Ordered Queue live in the
> generated `queue-view.md` next to this file, which is never hand-edited.

## Vision

The API Sheriff quality review of 2026-12 (reports in the API Sheriff repository under `.plan/orchestrator/quality-report-2026-12/archive/quality-report/`,
section "Dependency note: cui-http 3.3, and what belongs upstream" of `security-review.adoc`) found that several
gateway defects share one cause on this side: the URL-path pipeline is a one-way, decode-only canonicaliser, so
a proxy has no validated value to forward, and the header and forwarded packages leave name folding and family
stripping to the caller. cui-http 3.3 fixes none of them. This epic adds the missing contract in 3.4 so that
API Sheriff can delete its hand-written path guard. Done means both plans landed, 3.4 is on Maven Central, and
the API Sheriff epic `quality-report-2026-12` has been told so.

## Queue annotations

- PLAN-01 — carries the route-authorisation escape (API Sheriff QR-003) and the decode/re-encode defects
  (QR-011, QR-012, QR-017, QR-047, QR-052, QR-188). Run first.
- PLAN-02 — carries QR-035, QR-194, QR-073 and QR-130. Shares five files with PLAN-01; expect the overlap
  question when both are emitted in one round.

## Decisions

- 2026-12-25 — Target version 3.4; implementation through `/land-spec`, lane `runbook` (operator).
- 2026-12-25 — Plan profile `consolidating`, parallelization scope 2 (operator; the project default is 1).
- 2026-12-25 — Two plans instead of three: the attack-database work is a deliverable of each plan rather than a
  plan of its own, so every new rejection lands together with its corpus (consolidating profile).
- 2026-12-25 — The 3.4 release is an operator act through the `release` skill, not a staged plan.
- 2026-12-25 — The `land-spec` project skill is added to this repository by its own pull request, adapted from
  API Sheriff's; it is repository source and therefore outside this ledger.

## Open Defects

- none

## Watches

- After both plans landed: cut 3.4, then notify the API Sheriff epic `quality-report-2026-12` so its parked
  PLAN-09 is re-grounded and un-parked.
- The executor reported skew at init (executor 0.1.2316, lane 0.1.2317); within the tolerance `land-spec`
  accepts, re-check if it grows.
