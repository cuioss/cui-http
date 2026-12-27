# Landing Analysis: PLAN-04 — Cancellation of a client exchange through a derived future, and a test for the redirect-hop cancel

epic: cui-http-3-4-gateway-contract
workstream: WS-02
pr: #333 (https://github.com/cuioss/cui-http/pull/333), merged through the merge queue as `162c93556b7f7f400b99349c498ce31a8cf7fb9a`

> Landing record for one shipped plan. Written by the `analyze` verb on 2026-12-25 from the inbox message
> `rb-04-client-cancellation-through-derived-futures-001.md`, after verifying its claims against git, the CI
> abstraction and the merged code. `M/` stands for `cui-http-core/src/main/java/de/cuioss/http/client/`, `T/`
> for `cui-http-core/src/test/java/de/cuioss/http/client/`.

## Deliverable Fidelity vs Spec

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1. Probe, then restore or list | shipped-as-specified, plus added-unplanned | Restored: `M/handler/HttpHandler.java:714-749` (private `ExchangeFuture`), `M/adapter/ExchangeFuture.java` (package-private twin), used by `ETagAwareHttpAdapter.java:762`, `ResilientHttpAdapter.java:292`, `HttpAdapter.java:569`. No new public type. Added: the rule now also holds behind `ResilientHttpAdapter` and `withDeadline`, where 3.3 did not pass a derived cancel on; listed in the upgrade notes. |
| 2. Tests for the cancellation of a redirected exchange | shipped-modified | `T/handler/HttpHandlerCancellationTest.java:229`, `T/adapter/HttpAdapterCancellationTest.java:317`, 335. Only the `302` comes from MockWebServer; the stalled hop is a plain-socket `StalledBodyServer`. |
| 3. Upgrade notes | shipped-as-specified | `doc/upgrade-notes.adoc:207-279`. |

Git confirms 11 files in `162c935`; the four client test files are all added, none modified.
`doc/client-handlers-readme.adoc` is the one touched file no deliverable names; its content agrees with the change.

## Three-Layer Analysis

Read on three layers by one read-only leaf; the orchestrator re-read the points named below before writing
them. **By reading, no build, no test run, no write.**

- **Dispatch:** one read-only leaf per landing (`execution-context-level-3`) — reason: every full ship is read
  this way; this drain held one landing.
- **Verdict:** layer 1 findings; layer 2 findings; layer 3 findings. No blocker, no major.
- **Re-read by the orchestrator:** L3-1, L3-2, L3-3, L3-4, the two `ExchangeFuture` classes, and that no
  existing client test file changed. Every other row is the leaf's reading and stands as an unverified lead.

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence (file:line) |
|---------|-------|---------|----------|----------------------|
| L1-0 | 0: `sendAsync` made a plain future at `e7f8093` | checked | confirms | `M/handler/HttpHandler.java:692` |
| L1-1 | 1: before, it returned the JDK-derived chain | checked | confirms | `e7f8093^` lines 603-619 |
| L1-2 | 2: a derived JDK future passes a cancellation on | checked (JDK 25 source, by the leaf) / not_shown_by_reading (the probe runs, Java 27) | confirms | `MinimalFuture.newIncompleteFuture`, `cancel`; the lane's probe adds: only `cancel(true)` |
| L1-3 | 3: the ETag adapter cancelled from its own future only | checked | confirms | `M/adapter/ETagAwareHttpAdapter.java:792` |
| L1-4 | 4: no PLAN-03 test redirects and cancels | checked | confirms | `T/adapter/HttpAdapterDeadlineContractTest.java:209` |
| L1-5 | 5: the notes spoke of cancellation only | checked | confirms | `doc/upgrade-notes.adoc:72` at `e7f8093`; "existing calls keep their behaviour" was scoped to the deadline addition |
| L1-6 | deliverable 1 calls it a "restore" for any adapter call | checked | refutes | behind `ResilientHttpAdapter` it is new behaviour (`M/adapter/ResilientHttpAdapter.java:292`); minor, the lane listed it |

**Layer 1 verdict:** findings — 1 (minor, in the spec's wording)

### Layer 2 — Implemented

| Deliverable | Code trace | Test that can fail | Unexplained file / unborne claim | Verdict |
|-------------|------------|--------------------|---------------------------------|---------|
| 1 | `HttpHandler.java:714-749`, `ExchangeFuture.java` | `HttpHandlerCancellationTest.java:119`, `HttpAdapterCancellationTest.java:190` | none | checked |
| 2 | `HttpHandler.java:779-783`, 802 | `HttpHandlerCancellationTest.java:229` fails without line 780 | the mutation run quoted in the commit body counted 17 and 24 tests, the head classes hold 19 and 49: it ran on an earlier revision. The guard at `HttpHandler.java:802` has no test of its own | checked |
| 3 | `doc/upgrade-notes.adoc:240-279` | — | L2-1 (minor): nothing says what an `ETagAwareHttpAdapter` call yielded in 3.3 after a derived cancel; the overview row names only the redirect case (`:37`) | checked |

**Layer 2 verdict:** findings — 1 minor, 3 info

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 | `M/handler/HttpHandler.java:741`, `M/adapter/ExchangeFuture.java:73` | `d = sendAsync(..).thenApply(..); d.cancel(false); d.cancel(true)` | `super.cancel` returns true for a stage that is cancelled already, so the second call ends the exchange and all sibling stages; against "a stage that is done already leaves the request alone" | minor |
| L3-2 | `M/adapter/HttpAdapter.java:603` | `d = adapter.get().thenApply(f); withDeadline(d, t); d.cancel(false)` | the bounded future's `whenComplete` calls `d.cancel(true)`, which returns true, so one `cancel(false)` ends the request; no test passes a derived stage to `withDeadline` | minor |
| L3-3 | `M/adapter/ExchangeFuture.java:75`, `M/handler/HttpHandler.java:743` | `cancel(true)` on an already cancelled root from a second thread before the reference-clearing callback ran | `call.get()` is the root itself, so `cancel` re-enters until the reference is cleared; narrow window, possible `StackOverflowError` | minor |
| L3-4 | `M/adapter/ETagAwareHttpAdapter.java:765` | `cancel(true)` after the response arrived, while the converter runs, and the converter throws | `exchange.isCancelled()` is false, so HTTP-114 or HTTP-200 is logged for a call the caller gave up; against `HttpAdapter.java:176-177` | minor |
| L3-5 | `M/handler/HttpHandler.java:692` | a blocking callback chained to the returned future | the teardown is registered first and runs last, so the stop is delayed; the Javadoc warns about derived stages only. The lane names this residue | minor |
| L3-6 | `M/adapter/HttpAdapter.java:161` | `adapter.get().thenCompose(r -> adapter.post(x)).cancel(true)` after the GET finished | the POST runs on: a cancel reaches the call the stage was derived from, not calls started inside the chain; not stated | info |

Confirmed by the reading: every instance derivation goes through `newIncompleteFuture`; the redirect-hop
cancellation of `e7f8093` still holds (`HttpHandler.java:779-783`, 802); a derived cancel stops the retry
chain (`ResilientHttpAdapter.java:299-304`, 327, 367-370); no real failure is swallowed and no cache entry is
left half-written.

**Layer 3 not shown by reading:** the probe outcomes at `37b5626` and `e7f8093`; equal outcomes on Java 25
and 27 (the new tests carry no `@EnabledForJreRange` split).

**Layer 3 verdict:** findings — 6 (five minor, one info)

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| CLAUDE.md | CuiLogger only; JUnit 5 only; JSpecify | conforms | `HttpAdapterCancellationTest.java:37-61`, `ExchangeFuture.java:44` |
| ADR-0008 / spec | additive; no new public type; no new dependency | conforms | `ExchangeFuture.java:41` package-private, `HttpHandler.java:714` private; no `pom.xml` in the diff |
| spec | no sleep over five seconds; no existing client test changed | conforms | `StalledBodyServer.java:48` (4000 ms); four files added |
| spec | Java 25/27 split; gate, verify, Sonar | not_shown_by_reading | lane: 21,944 tests, Sonar 0, new-code coverage 100 % |

## Minors kept here (no deliverable)

| Finding | Severity | File:line |
|---------|----------|-----------|
| L3-1 a second `cancel(true)` on a cancelled stage ends the exchange | minor | `M/handler/HttpHandler.java:741` |
| L3-2 `cancel(false)` on a derived stage under `withDeadline` ends the request | minor | `M/adapter/HttpAdapter.java:603` |
| L3-3 unguarded re-entry of `cancel` | minor | `M/adapter/ExchangeFuture.java:75` |
| L3-4 a given-up call can still be logged | minor | `M/adapter/ETagAwareHttpAdapter.java:765` |
| L3-5 teardown runs after the caller's callbacks | minor | `M/handler/HttpHandler.java:692` |
| L2-1 notes silent on the 3.3 ETag outcome | minor | `doc/upgrade-notes.adoc:226` |
| L1-6, L3-6, the layer-2 infos | info | as listed above |

## Metrics and Anomalies

- Tokens: `unknown` (`missing_keys: total_tokens`, landing `complete: false`).
- Duration: merge 2026-12-25T21:36:37Z, landing message 21:45:00Z.
- Anomalies: about 55 minutes in the build queue in total; `review-gate --disposition` lines were refused as
  `disposition_unparsable`.

## Routing and Merge Behavior

- Review: merged on CodeRabbit's review of `ce933a2`; `377485a` was read only for its reply, `84acb96` by no
  reviewer; Sourcery did not review. Re-read at 2026-12-25T22:19:44Z: `unresolved_review_threads` 0 (agrees);
  `review_body_findings_total` 0 against the landing's 4 (its own count, stated as such): `undecidable`, the
  same misstatement as in PLAN-01 and PLAN-03. `review_body_findings_handled` 4: no `finding:` lines in the
  progress file, **not re-verified**.
- CI/merge: merge queue; no conflict reported. The diff went beyond the declared surface in
  `M/adapter/ResilientHttpAdapter.java`, `M/adapter/ExchangeFuture.java` (new) and
  `doc/client-handlers-readme.adoc`; none is on PLAN-02's surface.
- Halt-answer provenance: none.
- Sonar: landing `sonar_open_new_issues=0`; not re-read after the merge.

## Reconciliation Actions

- [x] row `status` → `shipped`; `pr` 333; `landing` `landings/PLAN-04.md`; `plan_marshall_plan_id` `04-client-cancellation-through-derived-futures`
- [x] claim verdicts persisted on the spec (claims 0-5), producer `cui-http-3-4-gateway-contract/analyze`
- [x] epic.md narrative reconciled; Open Defect for the incomplete landing (`total_tokens`)
- [x] resume anchor updated; `queue-view.md` regenerated and committed with the row change

## Follow-Ups

Routing under the `consolidating` profile (`standards/plan-profiles/consolidating.md`): the landing carried
only minors and infos, so this record closes them. No plan is staged — a closeout of a closeout whose landing
has only minors is what the profile forbids — and nothing is appended to PLAN-02, which is running.
