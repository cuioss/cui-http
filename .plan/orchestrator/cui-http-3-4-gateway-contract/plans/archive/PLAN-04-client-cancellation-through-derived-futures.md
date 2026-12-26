# PLAN-04: Cancellation of a client exchange through a derived future, and a test for the redirect-hop cancel

epic: cui-http-3-4-gateway-contract
workstream: WS-02

> Staged plan spec — one shippable unit of work, implemented through `/land-spec` (runbook lane).
> This spec is SELF-SUFFICIENT: the emitted command is a one-line pointer and carries no brief.
> See `persona-plan-orchestrator/standards/orchestration-model.md` for the tier and hand-off contract.

## Objective

Close the two major points the reading of the merged PLAN-03 (pull request 327, `e7f8093`) found. In 3.3
`HttpHandler.sendAsync` returned a future derived from the one the JDK client hands out, and cancelling any
stage a caller derived from it is said to have cancelled the request. Since `e7f8093` it returns a plain
`CompletableFuture`, so a cancellation of a derived stage stops there and the request runs on; up to Java 25 a
stalled body then holds the connection without end. The upgrade notes for 3.4 say existing calls keep their
behaviour and do not list this. And the change PLAN-03 made on purpose, that a cancellation reaches the hop of
a redirect that is in flight, has no test. This plan settles the first by a probe and either restores the 3.3
behaviour or lists the change, and adds the missing tests, before 3.4 is cut.

## Deliverables

1. **Probe, then restore or list.** Show with a test what a cancellation of a derived stage does at `37b5626`
   and at `e7f8093`: `handler.sendAsync(..).thenApply(..).cancel(true)` and `adapter.get().thenApply(..).cancel(true)`
   against a server whose body stalls. If 3.3 cancelled the request and 3.4 does not, restore it, so that a
   cancellation of a stage derived from the future of `sendAsync` or of an adapter call reaches the request in
   flight on whichever hop the exchange is, without giving up the redirect-hop cancellation of PLAN-03. If a
   restore is not possible without a new public type, list the change in the 3.4 upgrade notes as a behaviour
   change with what a caller does instead, and say so in the Javadoc of `sendAsync` and of `HttpAdapter`.
   - Skills: pm-dev-java:java-core, pm-dev-java:javadoc, pm-dev-java-cui:cui-http
   - Persona: implementer
2. **Tests for the cancellation of a redirected exchange.** A MockWebServer test in which the first response is
   a redirect and the second stalls: cancelling the future of `sendAsync`, and of an adapter call, after the
   redirect was followed ends the second request, and an exchange cancelled before the redirect response
   arrives follows no redirect. The test must fail when the hop publication in `sendAsyncHop` is removed.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-http-testing
   - Persona: module-tester
3. **Upgrade notes say what completes and what cancels.** Bring the 3.4 section of `doc/upgrade-notes.adoc`
   in line with the code: every completion of the returned future, not only a cancellation, ends the request
   in flight (`orTimeout`, `completeOnTimeout`, `complete`), and whatever deliverable 1 decided.
   - Skills: pm-documents:ref-asciidoc
   - Persona: documenter

**Done when:**

- A test cancels a stage derived from `sendAsync` against a stalled body and shows the request ended within
  three seconds, or the upgrade notes list the change under its own heading; the outcome of the probe at
  `37b5626` is stated in the pull request.
- A test cancels a redirected exchange and shows the second hop ended; it fails when
  `exchange.inFlight().set(hop)` is removed from `sendAsyncHop` and passes at the head.
- Every existing test under `cui-http-core/src/test/java/de/cuioss/http/client/` holds, unchanged.
- The quality gate and the full verify are green, and the tree carries no unattributed gate churn.
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to review.
  A failed read is recorded as `unknown`, never as `0`.

## Standing Constraints

- Target version is 3.4; this plan does not cut the release, and 3.4 is not cut before it landed.
- The published API grows additively (ADR-0008). No new dependency. Build through the executor only.
- Logging through `CuiLogger` and `LogRecord` only.
- Tests: JUnit 5, CUI generators and MockWebServer, no Mockito, PowerMock or Hamcrest. A test that waits uses
  short limits and never sleeps longer than five seconds. Java 25 and Java 27 both build in CI; a test whose
  outcome differs between them is split by `@EnabledForJreRange`.
- Sonar: an open finding is fixed in a pushed commit, or dismissed only on the operator's selection.

## Claim Labels

- OBSERVED: `sendAsync` creates a plain `CompletableFuture` and returns it; the hop in flight is cancelled from a `whenComplete` of that future — read at `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java` § `sendAsync` (line 650)
  - verdict: corroborated | checked_at: 162c935 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: at e7f8093 sendAsync made a plain CompletableFuture; replaced by ExchangeFuture in 162c935 (HttpHandler.java:714)
- OBSERVED: before `e7f8093` `sendAsync` returned the future of `sendAsyncHop`, composed with `thenCompose` from the one the JDK client returns — read at `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java` § `sendAsync` at `e7f8093^` (line 603)
  - verdict: corroborated | checked_at: 162c935 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: e7f8093^ HttpHandler.java:603-619 returned the thenCompose chain
- HYPOTHESIS: a future derived from the one the JDK client returns passes a cancellation on to the request, so in 3.3 a cancellation of a derived stage ended the request of the first hop — confirm/refute at `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java` § `sendAsyncHop` (the comment there states it) with the probe of deliverable 1 (verify-at-outline)
  - verdict: corroborated | checked_at: 162c935 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: JDK 25 MinimalFuture.newIncompleteFuture and cancel hand the cancelable on (leaf reading); the lane's probe at 37b5626 agrees, for cancel(true) only
- OBSERVED: `ETagAwareHttpAdapter` cancels the exchange only from the future it returns itself — read at `cui-http-core/src/main/java/de/cuioss/http/client/adapter/ETagAwareHttpAdapter.java` § `executeAsyncRequest` (line 773)
  - verdict: corroborated | checked_at: 162c935 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: ETagAwareHttpAdapter.java:792 cancels the exchange from the completion of its own future
- OBSERVED: none of the four test files PLAN-03 added issues a redirect and cancels — read at `cui-http-core/src/test/java/de/cuioss/http/client/adapter/HttpAdapterDeadlineTest.java` and its three siblings of `e7f8093`
  - verdict: corroborated | checked_at: 162c935 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: none of the four PLAN-03 test files both redirects and cancels (HttpAdapterDeadlineContractTest.java:209)
- OBSERVED: the upgrade notes speak of cancellation only and say existing calls keep their behaviour — read at `doc/upgrade-notes.adoc` § 3.4 (lines 47, 79-95)
  - verdict: corroborated | checked_at: 162c935 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: upgrade-notes.adoc at e7f8093 spoke of cancellation only; the keep-behaviour sentence was scoped to the deadline addition

## Expected Surface

- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java`
- HYPOTHESIS: `cui-http-core/src/main/java/de/cuioss/http/client/adapter/ETagAwareHttpAdapter.java`
- HYPOTHESIS: `cui-http-core/src/main/java/de/cuioss/http/client/adapter/HttpAdapter.java`
- OBSERVED: `cui-http-core/src/test/java/de/cuioss/http/client/handler/`
- OBSERVED: `cui-http-core/src/test/java/de/cuioss/http/client/adapter/`
- OBSERVED: `doc/upgrade-notes.adoc` [append]

## Dependencies and Sequencing

- Depends on: PLAN-03
- Overlaps with: PLAN-01 and PLAN-02 on `doc/upgrade-notes.adoc` only (appended); no shared source or test file.
- Adjacent to: the minors of the PLAN-03 landing (`landings/PLAN-03.md`), which this plan does not take up.

## Hand-Off Command

```text
/land-spec .plan/orchestrator/cui-http-3-4-gateway-contract/plans/PLAN-04-client-cancellation-through-derived-futures.md
```

Append `effort=<level>` to name the effort. The queue row's lane is `runbook`.

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
