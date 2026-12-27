<!-- condense-generation: 1 --> History of the epic cui-http-3-4-gateway-contract: the verbatim record of its narrative, kept append-only, cited as history.md:START-END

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

The Token-Sheriff quality review of 2026-12 (Token-Sheriff `doc/quality-report/`, revision `ea244474`) traced two
further gaps to this library, both in the HTTP client packages: a blocking call has no deadline for the whole
exchange (findings VS-1, VS-33, CL-2 there), and the adapter logs the text of a failed exchange as it arrived
(VS-10). They ride the same 3.4 as WS-02 / PLAN-03. PLAN-03 landed on 2026-12-25 (pull request 327); the reading
of its merged code left two major points that PLAN-04 closes. Done therefore means PLAN-01, PLAN-02 and PLAN-04
landed as well.

## Queue annotations

- PLAN-01 — landed 2026-12-25, pull request 326, `88990dc`; record in `landings/PLAN-01.md`, pair archived.
  It carried the route-authorisation escape (API Sheriff QR-003) and the decode/re-encode defects (QR-011,
  QR-012, QR-017, QR-047, QR-052, QR-188).
- PLAN-02 — carries QR-035, QR-194, QR-073 and QR-130. Was held back until PLAN-01 landed; free since then.
  PLAN-01 added tests under `security/validation/` and changed `PatternMatchingStage.java` and
  `SecurityDefaults.java`, which PLAN-02 also touches: it starts from `88990dc` or later.
- PLAN-03 — landed 2026-12-25, pull request 327, `e7f8093`; record in `landings/PLAN-03.md`, pair archived.
- PLAN-04 — landed 2026-12-25, pull request 333, `162c935`; record in `landings/PLAN-04.md`, pair archived.

## Decisions

- 2026-12-25 — Target version 3.4; implementation through `/land-spec`, lane `runbook` (operator).
- 2026-12-25 — Plan profile `consolidating`, parallelization scope 2 (operator; the project default is 1).
- 2026-12-25 — Two plans instead of three: the attack-database work is a deliverable of each plan rather than a
  plan of its own, so every new rejection lands together with its corpus (consolidating profile).
- 2026-12-25 — The 3.4 release is an operator act through the `release` skill, not a staged plan.
- 2026-12-25 — The `land-spec` project skill is added to this repository by its own pull request, adapted from
  API Sheriff's; it is repository source and therefore outside this ledger.
- 2026-12-25 — `next`: PLAN-01 emitted; PLAN-02 held back by the operator over six shared files (weight 5.0).
- 2026-12-25 — Token-Sheriff's cui-http findings are incorporated on the operator's instruction as a second
  workstream (WS-02) with one plan (PLAN-03): the client packages are outside WS-01's surface, so no open
  staged plan fits (consolidating profile). VS-10 is a minor on the Token-Sheriff side; it is planned here
  because the operator asked for it and because the library already has the sanitising function it does not use.
  The Token-Sheriff findings themselves stay there; only the statements about this library were removed from
  its report.
- 2026-12-25 — `analyze`: PLAN-03 reconciled as shipped (pull request 327). Its two major findings are staged
  as PLAN-04 in WS-02 on the operator's answer "Stage PLAN-04"; no open staged plan fits, PLAN-02 being the
  header and forwarded surface of WS-01 (consolidating profile). The minors and infos stay in
  `landings/PLAN-03.md`.
- 2026-12-25 — `analyze`: PLAN-01 reconciled as shipped (pull request 326). Its one major is a defect of the
  spec's own Done-when (`/public/..;/admin` under `lenient()`), settled by the owner in favour of ADR-0028
  during the run; nothing is planned from this landing, the minors stay in `landings/PLAN-01.md`.
- 2026-12-25 — `analyze`: PLAN-04 reconciled as shipped (pull request 333). Its landing carried only minors and
  infos; they stay in `landings/PLAN-04.md` and nothing is staged (consolidating profile).

## Open Defects

- Inbox message `rb-03-client-deadline-and-log-sanitising-001.md` (PLAN-03): landing incomplete,
  `missing_keys: total_tokens` (the harness measured none, value `unknown`). Reconciled as far as it goes; a
  paste from that run may still add the figure.
  [keep: open_item — the figure was never supplied; handle-open decides whether it is accepted as unknown]
- Inbox message `rb-01-canonical-path-contract-001.md` (PLAN-01): landing incomplete, `missing_keys: total_tokens`
  (value `unknown`). Reconciled as far as it goes.
  [keep: open_item — the figure was never supplied; handle-open decides whether it is accepted as unknown]
- Inbox message `rb-04-client-cancellation-through-derived-futures-001.md` (PLAN-04): landing incomplete,
  `missing_keys: total_tokens` (value `unknown`). Reconciled as far as it goes.
  [keep: open_item — the figure was never supplied; handle-open decides whether it is accepted as unknown]

## Watches

- After PLAN-02 landed (PLAN-01, PLAN-03 and PLAN-04 have): cut 3.4, then notify the API Sheriff epic `quality-report-2026-12` so its parked
  PLAN-09 is re-grounded and un-parked.
  [keep: owed_outside — PLAN-09 is a plan of the API Sheriff repository; the release and the notice are still owed]
- After 3.4 is released: tell Token-Sheriff that the deadline and the sanitised failure text exist, so its
  findings VS-1, VS-33, CL-2 and VS-10 can use them.
- All three landings report 0 review-body findings from `review-gate` beside 8, 9 and 4 counted by hand: the gate does
  not parse CodeRabbit's review body in this repository. A `land-spec` matter, outside this ledger.
<!-- end-condense-generation: 1 -->

<!-- close: 2026-12-27 -->
# Close of the epic, 2026-12-27

## Vision as pursued

The API Sheriff quality review of 2026-12 (reports in the API Sheriff repository under `.plan/orchestrator/quality-report-2026-12/archive/quality-report/`,
section "Dependency note: cui-http 3.3, and what belongs upstream" of `security-review.adoc`) found that several
gateway defects share one cause on this side: the URL-path pipeline is a one-way, decode-only canonicaliser, so
a proxy has no validated value to forward, and the header and forwarded packages leave name folding and family
stripping to the caller. cui-http 3.3 fixes none of them. This epic adds the missing contract in 3.4 so that
API Sheriff can delete its hand-written path guard. Done means both plans landed, 3.4 is on Maven Central, and
the API Sheriff epic `quality-report-2026-12` has been told so.

The Token-Sheriff quality review of 2026-12 (Token-Sheriff `doc/quality-report/`, revision `ea244474`) traced two
further gaps to this library, both in the HTTP client packages: a blocking call has no deadline for the whole
exchange (findings VS-1, VS-33, CL-2 there), and the adapter logs the text of a failed exchange as it arrived
(VS-10). They ride the same 3.4 as WS-02 / PLAN-03. PLAN-03 landed on 2026-12-25 (pull request 327); the reading
of its merged code left two major points that PLAN-04 closes. Done therefore means PLAN-01, PLAN-02 and PLAN-04
landed as well. On 2026-12-26 the operator added a closeout before the release: PLAN-05 takes up the minors
of the four landings, because the ledger is not read after it is archived. Done therefore means PLAN-05
landed too, before 3.4 is cut. PLAN-05 landed on 2026-12-26 (pull request 339); one of its tests failed once
on `main`, and the operator asked for a final cleanup plan that collects every open point, the test races
first. Done therefore means PLAN-06 landed as well, before 3.4 is cut. PLAN-06 landed on 2026-12-26 (pull
request 342) and PLAN-07, with the three small points it left, on 2026-12-27 (pull request 346). Every plan has
landed; the 3.4 release and the two notices remain.

## START HERE at the close

**Resume anchor**: 2026-12-27: READY TO CLOSE, not closed. 3.4 is released (pull request 355, on Maven Central, Java 21) and nifi-extensions uses it. PLAN-01 to PLAN-07 shipped and archived, queue and inbox empty, no open defect. Both notices are filed (inbox message 001 in API Sheriff and TokenSheriff, epic quality-report-2026-12). Still owed, and no longer read after the archive unless moved out: dismiss code-scanning alerts 98 and 103; decide on a check that keeps the dependencies on Java 21. NEXT: on the operator's word, close, archive and land the ledger a last time.
**Phase**: orchestrating
**Plan profile**: consolidating
**Inbox (derived)**: 0 queued, 9 archived
**Archived**: 7 rows in queue/archive/, 7 files in plans/archive/ and 2 charters in workstreams/archive/
**Queue** (staged, in order):
- (empty)

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| — | (empty) | — | — | — | — |

## Queue outcome

Shipped 7, closed unshipped 0, parked 0.

| Plan | Slug | Status | Pull request | Record |
|---|---|---|---|---|
| PLAN-01 | canonical-path-contract | shipped | 326 | landings/PLAN-01.md |
| PLAN-02 | header-and-forwarded-hardening | shipped | 336 | landings/PLAN-02.md |
| PLAN-03 | client-deadline-and-log-sanitising | shipped | 327 | landings/PLAN-03.md |
| PLAN-04 | client-cancellation-through-derived-futures | shipped | 333 | landings/PLAN-04.md |
| PLAN-05 | closeout | shipped | 339 | landings/PLAN-05.md |
| PLAN-06 | final-cleanup | shipped | 342 | landings/PLAN-06.md |
| PLAN-07 | ping-unknown | shipped | 346 | landings/PLAN-07.md |

## Decisions

- 2026-12-25 — Target version 3.4; implementation through `/land-spec`, lane `runbook` (operator).
- 2026-12-25 — Plan profile `consolidating`, parallelization scope 2 (operator; the project default is 1).
- 2026-12-25 — Two plans instead of three: the attack-database work is a deliverable of each plan rather than a
  plan of its own, so every new rejection lands together with its corpus (consolidating profile).
- 2026-12-25 — The 3.4 release is an operator act through the `release` skill, not a staged plan.
- 2026-12-25 — The `land-spec` project skill is added to this repository by its own pull request, adapted from
  API Sheriff's; it is repository source and therefore outside this ledger.
- 2026-12-25 — `next`: PLAN-01 emitted; PLAN-02 held back by the operator over six shared files (weight 5.0).
- 2026-12-25 — Token-Sheriff's cui-http findings are incorporated on the operator's instruction as a second
  workstream (WS-02) with one plan (PLAN-03): the client packages are outside WS-01's surface, so no open
  staged plan fits (consolidating profile). VS-10 is a minor on the Token-Sheriff side; it is planned here
  because the operator asked for it and because the library already has the sanitising function it does not use.
  The Token-Sheriff findings themselves stay there; only the statements about this library were removed from
  its report.
- 2026-12-25 — `analyze`: PLAN-03 reconciled as shipped (pull request 327). Its two major findings are staged
  as PLAN-04 in WS-02 on the operator's answer "Stage PLAN-04"; no open staged plan fits, PLAN-02 being the
  header and forwarded surface of WS-01 (consolidating profile). The minors and infos stay in
  `landings/PLAN-03.md`.
- 2026-12-25 — `analyze`: PLAN-01 reconciled as shipped (pull request 326). Its one major is a defect of the
  spec's own Done-when (`/public/..;/admin` under `lenient()`), settled by the owner in favour of ADR-0028
  during the run; nothing is planned from this landing, the minors stay in `landings/PLAN-01.md`.
- 2026-12-25 — `analyze`: PLAN-04 reconciled as shipped (pull request 333). Its landing carried only minors and
  infos; they stay in `landings/PLAN-04.md` and nothing is staged (consolidating profile).
- 2026-12-25 — `cleanup` and `condense`: the narrative up to here is preserved verbatim in `history.md`
  (generation 1); nothing was relocated, four entries were kept with a marker.
- 2026-12-25 — `handle-open` (threshold 90, knob): the release watch stays armed, its trigger is the landing of
  PLAN-02 (row `running`); follow-up named: the operator cuts 3.4 with the `release` skill and the notice to the
  API Sheriff epic `quality-report-2026-12` goes out after it. Decided by the orchestrator, confidence 95.
- 2026-12-25 — `handle-open`: the Token-Sheriff watch stays armed, its trigger is the 3.4 release; follow-up
  named: the notice to Token-Sheriff after the release. Decided by the orchestrator, confidence 95.
- 2026-12-25 — `handle-open`: the watch on `review-gate` reporting 0 review-body findings is retired on a
  positive account: `.claude/skills/land-spec/SKILL.md:288-292` and `:330` already tell a run that the gate has
  counted 0 for CodeRabbit's "Architecture Findings" and "Additional comments", to read every review body itself
  and to take `review_body_findings_total` from its own count, naming the difference. The counts 8, 9 and 4 in
  the three landings therefore follow the runbook; the words "the lane's misstatement" in `landings/PLAN-01.md`,
  `landings/PLAN-03.md` and `landings/PLAN-04.md` are withdrawn by this entry. Decided by the orchestrator,
  confidence 95.
- 2026-12-25 — `handle-open`: the three Open Defects "landing incomplete, `missing_keys: total_tokens`" of
  PLAN-01, PLAN-03 and PLAN-04 (history.md:65-74) are retired on the operator's answer "accept as unknown and
  retire all three": the harness measured no token figure, and the landing records state it as unobserved.
  Decided by the operator.
- 2026-12-26 — `analyze`: PLAN-02 reconciled as shipped (pull request 336). Its landing carried only minors
  and infos; they stay in `landings/PLAN-02.md` and nothing is staged (consolidating profile). Every plan of
  the epic has landed; the release and the two notices remain.
- 2026-12-26 — `cleanup` and `condense` (second pass): the corpus is empty, nothing was relocated;
  `condense` took no new snapshot because this file carries the snapshot marker (generation 1 stands).
- 2026-12-26 — `handle-open` (threshold 90, knob): the Open Defect "landing incomplete,
  `missing_keys: total_tokens`" of PLAN-02 is retired on the operator's answer of 2026-12-25 to the three
  identical defects ("accept as unknown"): the message states `total_tokens=unknown`, the harness measured no
  figure, and `landings/PLAN-02.md` states it as unobserved. Decided by the orchestrator, confidence 95.
- 2026-12-26 — `handle-open`: the release watch has fired (PLAN-02 landed, the queue is empty). It stays open
  until 3.4 is released; follow-up named: the operator cuts 3.4 with the `release` skill, then the notice to
  the API Sheriff epic `quality-report-2026-12` goes out. Decided by the orchestrator, confidence 95.
- 2026-12-26 — `handle-open`: the Token-Sheriff watch stays armed, its trigger is still the 3.4 release.
  Decided by the orchestrator, confidence 95.
- 2026-12-26 — Closeout staged on the operator's answer "yes" and their rule that whatever stays in the epic
  is dropped once it is archived: every minor of the four landing records that names a wrong statement, an
  unsanitised text or a rule the code does not keep is planned in PLAN-05 (WS-01; it also covers the client
  packages). The orchestrator first staged two plans split by surface; the operator decided "make it one
  plan", so the staging commit was reverted and one plan of six deliverables is staged; the scope-bloat
  guard is overridden by that decision. Not planned, on purpose: the streaming body handler that ends the
  exchange at the headers, the declined review suggestions (a case registry for the databases, a generated
  ADR index, reflection-derived inventories), and that only `_` and `-` fold in a header name (fixed by the
  spec of PLAN-02).
- 2026-12-26 — The 3.4 release now waits for PLAN-05; the release watch is changed accordingly.
- 2026-12-26 — `analyze` of PLAN-05 (pull request 339, `365bc92`): shipped, no blocker. All 21 claims of the
  spec corroborated at `36b4ac2`. Three majors by reading: `targetForMessage` names
  `https://user:pa/s?s@host/data` as `https://user:pa/s` (re-read by the orchestrator); two deadline tests read
  `isCancelled()` too early (one failed once on `main`, repaired by the open pull request 340); the builder's
  `IllegalArgumentException` keeps the URI parser's exception, which quotes the input, as its cause.
- 2026-12-26 — Final cleanup staged as PLAN-06 on the operator's request ("collect all open issues,
  especially the test race conditions"). Decided by the orchestrator, for the operator to overrule: the
  parser's exception is no longer kept as cause (in line with PLAN-05, deliverable 2(b)); pull request 340
  stays with the run that opened it and is PLAN-06's precondition, not part of it; code-scanning alerts are
  never dismissed by a run. Not planned, on purpose: `https://user:1234/x@host/path` (host, port and path by
  RFC 3986), a deterministic test of the guard `pending != this` (not observable), a change of the order in
  which `withDeadline` cancels a derived stage and the call.
- 2026-12-26 — The 3.4 release now waits for PLAN-06 and for pull request 340.
- 2026-12-26 — `analyze` of pull request 340 (`b2cb4c5`), the follow-up to PLAN-05: F2 and F7 of
  `landings/PLAN-05.md` are closed. The staged PLAN-06 is re-cut to that base: C1, C2 and the precondition are
  out, the alerts are 98 and 103, lines are those of `b2cb4c5`. F6 holds for two of its three places: the
  document already links to the section with the full recipe. The 3.4 release waits for PLAN-06 alone.
- 2026-12-26 — `cleanup`, `condense` and `handle-open` (threshold 90, knob) after pull request 340: nothing
  relocated, no new snapshot (generation 1 stands); no open defect, no open question; both watches carry a
  decision that still holds, so nothing was decided anew.
- 2026-12-26 — `analyze` of PLAN-06 (pull request 342, `872dcec`): shipped, no blocker, no major. Three small
  points became Open Defects, the dismissal of two alerts a Watch. Every plan of the epic has landed.
- 2026-12-26 — `cleanup` and `condense` after PLAN-06: corpus empty, nothing relocated, no new snapshot
  (generation 1 stands).
- 2026-12-26 — `handle-open` (threshold 90, knob) after PLAN-06: the release watch has fired and stays open until
  3.4 is out; follow-up: the operator cuts 3.4 with the `release` skill, after the answers on P1 to P3, then the
  notice to API Sheriff. The Token-Sheriff watch stays armed until the release. The alert watch stays open until
  the operator has dismissed 98 and 103. Decided by the orchestrator, confidence 95. P1, P2 and P3 are below the
  threshold and go to the operator one by one.
- 2026-12-26 — `handle-open`, P1: the operator answered "1", fix before 3.4 in one more small plan. Decided by the
  operator; staged as PLAN-07.
- 2026-12-26 — `handle-open`, P2 and P3: re-analysed after that answer, since a plan now exists and both cost next
  to nothing in it; the operator's rule is that nothing worth fixing stays in the ledger. Both are deliverables of
  PLAN-07. Decided by the orchestrator, confidence 95, for the operator to overrule.
- 2026-12-26 — The 3.4 release waits for PLAN-07.
- 2026-12-27 — `analyze` of PLAN-07 (pull request 346, `b3707dc`): shipped, no finding. P1, P2 and P3 are closed.
  Every plan of the epic has landed.
- 2026-12-27 — CodeRabbit's question in pull request 346, whether to open an issue for generating the tables of
  `doc/LogMessages.adoc` from the constants, is not taken up: `LogMessagesDocumentationTest` already fails the
  build when a row drifts, and CodeRabbit withdrew the finding. Decided by the orchestrator, confidence 95.
- 2026-12-27 — `cleanup` and `condense` after PLAN-07: corpus empty, nothing relocated, no new snapshot
  (generation 1 stands).
- 2026-12-27 — `handle-open` (threshold 90, knob) after PLAN-07: no open defect, no open question. The release watch
  has fired, nothing holds 3.4 any more; follow-up: the operator cuts it with the `release` skill, then the notice
  to API Sheriff goes out. The Token-Sheriff watch stays armed until the release. The alert watch stays open until
  the operator has dismissed 98 and 103; it does not hold the release. Decided by the orchestrator, confidence 95.
- 2026-12-27 — The operator released 3.4 with the `release` skill (pull request 355, tag `3.4`, on Maven Central;
  every class of both jars has class file version 65). It contains pull request 352 (`063a023`), which compiles
  the library for Java 21 again and was made outside this epic. Open around it, and in no plan: `cui-java-tools`
  on `main` still compiles for Java 25, so its next release breaks this library on Java 21; no check here
  would show it; `nifi-extensions` got no update to 3.4, because `project.yml` names `version.cui.http` and
  its POM has `version.cui-http`. The two notices can go out now.
- 2026-12-27 — The `nifi-extensions` point of the entry above is closed: it uses 3.4 (its pull request 759) and the
  property has the name the release looks for. Six other repositories no longer name a property it does not
  have, and the release job fails when an update reports an error (cuioss-organization pull request 384).
  `cui-java-tools` on Java 25 and the missing check in this repository stay open.
- 2026-12-27 — Preparing the close (operator: "prepare to close"): both notices are filed, each as
  `inbox/cui-http-3-4-gateway-contract-001.md` of the epic `quality-report-2026-12`, one in API Sheriff (re-ground
  and un-park PLAN-09) and one in TokenSheriff (VS-1, VS-33, CL-2, VS-10). The release watch and the Token-Sheriff
  watch are retired on that account. Neither receiving ledger was otherwise touched.
- 2026-12-27 — `cui-java-tools` on `main` compiles for Java 21 (`maven.compiler.release` 21 in its POM, read at
  `f54bbca`), so that point of the release entry is closed. The missing check in this repository stays open.

## Open Defects

- none

## Watches

One entry is live. The release watch and the Token-Sheriff watch (history.md:78-82) are retired, see Decisions of
2026-12-27; the third (history.md:83-84) was retired by `handle-open` earlier.

- Code-scanning alerts 98 and 103 (`java/internal-representation-exposure` on `ForwardedResolverConfig`) are open
  on `main` and false positives, both sets are unmodifiable. The operator dismisses them; no plan does.
  [keep: owed_outside — the dismissal is an act of the operator on GitHub and still owed]
  [decided 2026-12-26: open until dismissed — see Decisions, `handle-open` after PLAN-06]


## Carried forward as leads

- Code-scanning alerts 98 and 103: the operator dismisses them; last recorded as open, not re-checked at the close.
- No check in this repository keeps the dependencies on Java 21 or earlier.

## Closing rationale

Every plan has shipped, 3.4 is on Maven Central, and the epics `quality-report-2026-12` of API Sheriff and
TokenSheriff have been told through their inboxes. The operator ordered close, archive and land on 2026-12-27.
