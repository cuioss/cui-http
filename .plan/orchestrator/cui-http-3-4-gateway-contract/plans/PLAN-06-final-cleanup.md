# PLAN-06: Final cleanup for 3.4: test races in the client tests and the open points of the closeout

epic: cui-http-3-4-gateway-contract
workstream: WS-01

> Staged plan spec — one shippable unit of work, implemented through `/land-spec` (runbook lane).
> This spec is SELF-SUFFICIENT: the emitted command is a one-line pointer and carries no brief.
> See `persona-plan-orchestrator/standards/orchestration-model.md` for the tier and hand-off contract.

## Objective

Close what the reading of PLAN-05 (pull request 339, merge commit `365bc92`) left open, before 3.4 is cut.
The main part is the client tests that depend on timing: one of them failed once on `main` after that merge
(`HttpAdapterCancellationTest.deadlineOnDerivedStageEndsTheRequest[2]`, run 51966727331, job `sonar-build`),
and a sweep of the 49 test files under `cui-http-core/src/test/java/de/cuioss/http/client/` and
`.../forwarded/` found 21 places of the same kind, listed under deliverable 1. The second part is the text
that names a request target in a log line or an exception: one shape still prints part of a password. The
rest is documents and residue. The epic's ledger is not read after it is archived, so what this plan does
not take up is dropped.

Precondition, pull request 340 (`fix/05-closeout-deadline-test`): it repairs C1 and C2 below and corrects the
Javadoc of `HttpAdapter.withDeadline`. It was open with green checks when this spec was written. The run
reads its state first. Merged: nothing to do for C1 and C2 but to confirm them on the base. Open: the run
does not start a second repair of the same lines; it reports the state and asks the operator whether to wait
or to take the branch over. Closed without a merge: this plan does both repairs.

## Deliverables

1. **Test races and timing dependence in the client tests.** Make every test below decide by an event and
   not by a moment. The rule for all of them: a state another thread sets is awaited (a future, a latch, a
   bounded poll), never read once right after a signal that does not order it; a pause that only has to be
   "long enough for the test to act" is several seconds and is cut short by the test itself, so the suite
   does not get slower; a pause that only has to be "short" stays. Paths are under
   `cui-http-core/src/test/java/de/cuioss/http/client/`. The likelihoods are a reading, not a measurement.

   | # | Where | What | Repair |
   |---|-------|------|--------|
   | C1 | `adapter/HttpAdapterCancellationTest.java:374-389` `deadlineOnDerivedStageEndsTheRequest` | `future.isCancelled()` is read after `bounded.get`; the timer thread cancels the derived stage first, which releases the test, and the call after it. The 500 ms deadline also starts before the `headersSent` await. Failed on `main`. | pull request 340 |
   | C2 | `adapter/HttpAdapterDeadlineContractTest.java:254-264` `deadlineOnDerivedStageCancelsTheCall` | the same read | pull request 340 |
   | C3 | `adapter/ResilientHttpAdapterIntegrationTest.java:298-333` `cancellingMidBackoffShouldIssueNoFurtherRequest` | the cancel must land inside a 300 ms backoff after a poll of about 100 ms; the counter in `adapter/TestApiDispatcher.java:67` is not volatile; the handler is closed on success only | a backoff of several seconds, a volatile or atomic counter, close in `finally` or try-with-resources |
   | C4 | `adapter/HttpAdapterCancellationTest.java:240-252` `cancellingDerivedStageDuringThePauseAbandonsTheRetry` | the cancel must land inside the 400 ms `RETRY_PAUSE` (`:98`); it can also land before the 503 arrives and pass without testing the pause | a longer pause, and await the first response before cancelling |
   | C5 | `adapter/ResilientHttpAdapterTest.java:626-652` `cancellingDuringBackoffPreventsFurtherAttempts` | exactly one attempt, cancel inside a 150 ms backoff | a long delay |
   | C6 | `adapter/HttpAdapterDeadlineTest.java:108-139` | wall clock under 3 s for a 1 s deadline; `headersSent.await(2s)` | a wider upper bound, or assert the outcome and drop the upper bound |
   | C7 | `adapter/HttpAdapterDeadlineTest.java:141-158`, its own stalled server at `:319-331` `deadlineReleasesTheConnection` | a connection reset counts as "not closed", unlike `handler/StalledBodyServer.java:142-145` | use `StalledBodyServer` |
   | C8 | `adapter/HttpAdapterDeadlineTest.java:160-196` | `get(3s)` against a 5 s server stall or a 1 s read timeout; the second variant runs on Java 26 and later only, so in CI only | wider limits |
   | C9 | `adapter/HttpAdapterCancellationTest.java:273-297` `blockingCallbackOnTheReturnedFutureDelaysTheEndOfTheRequest` | depends on the JDK's undocumented LIFO order of dependents | make the test independent of the order, or state the dependence in the test and fail with a message that names it |
   | C10 | `adapter/HttpAdapterCancellationTest.java:273-370`, `:466-481`; `handler/HttpHandlerCancellationTest.java:143-198`, `:219-237` | a hidden budget: `handler/StalledBodyServer.java:56` closes after 4000 ms, so "still running" (500 ms), the cancel and the observation must fit inside it | a longer server limit, ended by the test |
   | C11 | `adapter/HttpAdapterDeadlineContractTest.java:189-210` | 200 repetitions with a 10 ms deadline; finds a regression only if the timer acts within 5 ms and the order is LIFO | decide the race by construction (complete the exchange from inside the hook the deadline runs) or state in the test that the detection is by chance |
   | C12 | `adapter/HttpAdapterDeadlineContractTest.java:218-250` | a 2 s deadline that `supplyAsync` must not miss; under FIFO it passes without testing | as C9 |
   | C13 | `adapter/ExchangeFutureTest.java:120-146` | needs at least one lost race in 5000 (`endedElsewhereFirst > 0`) | force the lost race with a latch between the `isDone()` read and the completion, or drop the lower bound and keep the invariant |
   | C14 | `handler/HttpHandlerCancellationTest.java:309-369` | sets the global `ProxySelector`; needs the JDK to call `select` synchronously and once per request | restore the selector in `finally`; mark the test as not safe for parallel execution (`@Isolated` or `@ResourceLock`) |
   | C15 | `adapter/HttpAdapterCancellationTest.java:413-427`, `:525-543`; `handler/HttpHandlerCancellationTest.java:280-300`, `:331-334` | "not logged" and "not connected" are asserted after a fixed 500 ms; the `converted` latch opens before the converter returns, so a late log line is missed: a false pass | await the end of the pipeline, then assert the absence |
   | C16 | `handler/HttpHandlerFailureTextTest.java:386-409` | a port is reserved, released and then expected to refuse | keep the socket bound and unaccepted, or use a closed server's port only with a retry on the rare reuse |
   | C17 | `handler/HttpHandlerTest.java:492-516` | a real DNS lookup of a name that must not exist; handlers not closed | a name under `.invalid` (RFC 6761), close the handlers |
   | C18 | `adapter/HttpAdapterCancellationTest.java:114-122`; static dispatcher state in `adapter/ETagAwareHttpAdapterTest.java` | shared static counters, reset per test | per-test state, or state the dependence on sequential execution next to C14 |
   | C19 | `adapter/RetryConfigTest.java:374-399` `shouldBeThreadSafe` | exceptions in the spawned threads never reach the assertion: the test cannot fail | collect the failures and assert none |
   | C20 | `handler/OneShotTlsServer.java:58-73` | one `read()` before it responds and closes; can cause a reset | read the request to its end |
   | C21 | `handler/HttpHandlerHttpsIntegrationTest.java:113-121` | certificate `notBefore = now`; a clock step back fails it | `notBefore` some minutes in the past |

   Further: the ETag tests call `join()` without a limit, which hangs the build where it should fail; give
   them a limit. The lost-race case of `ExchangeFutureTest` covers the adapter's class only; add the same case
   for the private twin in `HttpHandler` through its public surface, or say in the pull request why it cannot
   be reached. Verify each entry at the outline against the code; an entry that does not hold is reported
   with the reason and left alone. No production code changes for this deliverable.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-http-testing, pm-dev-java-cui:cui-testing
   - Persona: module-tester
2. **The target in a message.** In `HttpHandler`:
   (a) `withoutUserInformation` tests for an `@` only in the text in front of the query where the authority
   ends at a `/`, so `https://user:pa/s?s@api.example.org/data` is named `https://user:pa/s` (and the same
   with `#`, and for `https://user:pa ss/wo?rd@host`). Test the whole rest of the target, so that such a
   target is named by its opening alone, as the Javadoc of `targetForMessage` and `doc/LogMessages.adoc` say.
   (b) A target that does not start with its scheme and has no `//` (a leading blank or U+00A0 in a `Location`
   value: ` https:user:secret@host/x`) is named whole. Where there is no authority and an `@` stands in the
   target, name nothing of what stands in front of the `@`.
   (c) The builder's `IllegalArgumentException("Invalid URL: …")` keeps the URI parser's exception as its
   cause, and that exception's message quotes the whole string, so `https://user:p^w@host/` prints the
   password under `Caused by:`. Decided by the orchestrator on 2026-12-26, in line with deliverable 2(b) of
   PLAN-05 (a rejected header value keeps no JDK cause): the cause is not kept; the message carries the
   parser's reason and index without the input. The same for the malformed `Location` at
   `HttpHandler.java:933-937`. `doc/upgrade-notes.adoc` (`u34-failure-text`) says "the parser's exception is
   the cause" and is corrected.
   (d) `@ToString` of `HttpHandler` prints `uri` with user information and query; print it through
   `targetForMessage`.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:javadoc, pm-dev-java-cui:cui-http
   - Persona: implementer
3. **The strip recipe where it is still halved.** `ForwardedHeaderResolver` (class Javadoc), the Javadoc of
   `ForwardedHeaderFamily` and `doc/forwarded-header-resolution.adoc` (lines 225-229) tell the caller to remove
   the names `unmanagedHeaderNames()` returns and stop there. Add the second half, another spelling of a
   managed name (`HeaderNameFold.isOtherSpellingOfAny` over `managedHeaderNames()`), or point to the
   "Managed families" section that has it. State in the Javadoc of `sanitizeForMessage` that zero-width
   characters (U+200B to U+200D, U+2060, U+FEFF) are not replaced, or replace them; say which in the pull
   request.
   - Skills: pm-dev-java:javadoc, pm-documents:ref-asciidoc
   - Persona: documenter
4. **Residue of the closeout.** (a) Code-scanning alerts 98 (`java/internal-representation-exposure` on
   `ForwardedResolverConfig.managedHeaderNames()`) and 99 to 102 (`ETagAwareHttpAdapterFailureTextTest`: a
   parameter "unused", three variables "never read") are open. Read each. Where the code can be written so
   that the alert does not arise without losing anything (the values of 99 to 102 are read inside the lambdas
   of `assertAll`), do that; otherwise name the alert to the operator for dismissal with the reason. Dismiss
   nothing. (b) Run the full `verify`, not only `verify -Ppre-commit`: PLAN-05's Done-when asked for it and its
   landing cites the quality gate alone. (c) Run the suite of `cui-http-core` three times in a row locally and
   name every test that fails in any of them.
   - Skills: pm-dev-java:java-core, pm-dev-java:junit-core
   - Persona: implementer

**Done when:**

- Pull request 340 is merged, or its two repairs are part of this plan's pull request; the pull request says
  which.
- For each of C3 to C21 the pull request names: repaired (with the commit), or does not hold (with the
  reason), or stated in the test (C9, C11, C12, C18 may be stated). None is left without one of the three.
- No test under `cui-http-core/src/test/java/de/cuioss/http/client/` asserts the absence of a log line or of
  a connection after a fixed wait alone.
- `RetryConfigTest.shouldBeThreadSafe` fails when a spawned thread throws; shown once by a temporary change
  that is not committed, and said in the pull request.
- No `join()` without a limit on a request future in the ETag tests.
- `targetForMessage("https://user:pa/s?s@api.example.org/data")` and the same with `#` return `https://`;
  both rows fail at `365bc92` and pass at the head.
- `targetForMessage(" https:user:secret@host/x")` and the same with U+00A0 in front contain neither `user` nor
  `secret`; fails at `365bc92`.
- `HttpHandler.builder().url("https://user:p^w@host/").build()` throws an exception whose message and whose
  whole cause chain do not contain `p^w`; the test walks the chain; fails at `365bc92`.
- `toString()` of a handler built with `https://user:secret@host/path?token=t` contains neither `secret` nor
  `token=t`; fails at `365bc92`.
- Each accepted counterpart still passes: `https://host/path`, `https://host:8443/path`,
  `urn:isbn:0451450523` are named as before.
- The three places of deliverable 3 name both halves of the recipe or point to the section that does.
- Alerts 98 to 102 are closed by a code change, or named to the operator; none is dismissed by the run.
- The full `verify` is green on Java 25 locally and the checks are green on Java 25 and 27; three local runs
  of the `cui-http-core` suite in a row are green, and the pull request gives the three results.
- The suite of `cui-http-core` does not take more than 30 seconds longer than at `365bc92`; the pull request
  gives both durations.
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to review.
  A failed read is recorded as `unknown`, never as `0`.

## Standing Constraints

- Target version is 3.4; this plan does not cut the release, and 3.4 is not cut before it landed.
- Deliverable 1 changes test code only. If a test cannot be made stable without a change in production code,
  the run stops at that test and reports it; it does not change the order in which `withDeadline` cancels a
  derived stage and the call.
- The published API grows additively (ADR-0008); no new public type in the client packages. No new
  dependency. Build through the executor only.
- Logging through `CuiLogger` and `LogRecord` only; no log identifier changes its meaning.
- Tests: JUnit 5, CUI generators and MockWebServer, no Mockito, PowerMock or Hamcrest; every new rejection
  has a legitimate counterpart that is accepted. No test sleeps longer than five seconds; a long pause in a
  server or a retry configuration is ended by the test. No `@RepeatedTest` is added to make a race visible,
  and no retry of a failed test (`rerunFailingTestsCount` or an extension) is added.
- Java 25 and Java 27 both build in CI; a test whose outcome differs between them is split by
  `@EnabledForJreRange`.
- Sonar: an open finding is fixed in a pushed commit, or dismissed only on the operator's selection.
- Before a build is started, look for a running build of another session and wait for it; the look and the
  build are two commands.

## Claim Labels

- OBSERVED: the test reads `future.isCancelled()` in the same `assertAll` that follows `bounded.get` — read at `cui-http-core/src/test/java/de/cuioss/http/client/adapter/HttpAdapterCancellationTest.java` § `deadlineOnDerivedStageEndsTheRequest` (lines 380-388)
  - verdict: corroborated | checked_at: 365bc92 | by: cui-http-3-4-gateway-contract/cleanup | rescoped: n/a | evidence: re-read by the orchestrator at 365bc92 during analyze of PLAN-05
- OBSERVED: `withoutUserInformation` cuts `behind` from the text without query where the authority ends at a slash — read at `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java` § `withoutUserInformation` (lines 1087-1100)
  - verdict: corroborated | checked_at: 365bc92 | by: cui-http-3-4-gateway-contract/cleanup | rescoped: n/a | evidence: re-read by the orchestrator at 365bc92 during analyze of PLAN-05
- OBSERVED: a target without an authority and without a scheme at its start is returned as `withoutQuery` — read at `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java` § `withoutCredentialParts` (line 1076)
  - verdict: corroborated | checked_at: 365bc92 | by: cui-http-3-4-gateway-contract/cleanup | rescoped: n/a | evidence: re-read by the orchestrator at 365bc92 during analyze of PLAN-05
- OBSERVED: the builder throws `IllegalArgumentException` with the parser's exception as cause — read at `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java` § the builder's URI resolution (lines 1772 and 1798)
  - verdict: corroborated | checked_at: 365bc92 | by: cui-http-3-4-gateway-contract/cleanup | rescoped: n/a | evidence: re-read by the orchestrator at 365bc92 during analyze of PLAN-05
- OBSERVED: the class carries `@ToString` and `uri` is not excluded — read at `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java` (line 247)
  - verdict: corroborated | checked_at: 365bc92 | by: cui-http-3-4-gateway-contract/cleanup | rescoped: n/a | evidence: re-read by the orchestrator at 365bc92 during analyze of PLAN-05
- OBSERVED: the resolver's class Javadoc names `unmanagedHeaderNames()` alone — read at `cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderResolver.java` § class Javadoc (lines 79-83)
  - verdict: corroborated | checked_at: 365bc92 | by: cui-http-3-4-gateway-contract/cleanup | rescoped: n/a | evidence: re-read by the orchestrator at 365bc92 during analyze of PLAN-05
- HYPOTHESIS: the entries C3 to C21 of deliverable 1 hold as described — confirm/refute at `cui-http-core/src/test/java/de/cuioss/http/client/` § the lines each entry names (verify-at-outline)
- HYPOTHESIS: the surefire configuration runs the tests of `cui-http-core` one after another in one fork — confirm/refute at `pom.xml` and the parent pom `cui-java-parent` (verify-at-outline)
- HYPOTHESIS: a `Location` value with a leading blank reaches the handler over HTTP/2 and one with a leading U+00A0 over HTTP/1.1 — confirm/refute with a test at `cui-http-core/src/test/java/de/cuioss/http/client/handler/HttpHandlerFailureTextTest.java` (verify-at-outline)
- HYPOTHESIS: `doc/forwarded-header-resolution.adoc` (lines 225-229) and the Javadoc of `ForwardedHeaderFamily` (lines 32-34) give the first half of the recipe only — confirm/refute at those lines (verify-at-outline)
- HYPOTHESIS: code-scanning alerts 98 and 99 to 102 are open and are false positives — confirm/refute at the repository's code-scanning alerts (verify-at-outline)

## Expected Surface

- OBSERVED: `cui-http-core/src/test/java/de/cuioss/http/client/`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java`
- HYPOTHESIS: `cui-http-core/src/main/java/de/cuioss/http/client/adapter/HttpAdapter.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderResolver.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderFamily.java`
- HYPOTHESIS: `cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedResolverConfig.java`
- OBSERVED: `doc/forwarded-header-resolution.adoc`
- OBSERVED: `doc/LogMessages.adoc`
- OBSERVED: `doc/upgrade-notes.adoc` [append]

## Dependencies and Sequencing

- Depends on: none
- Overlaps with: pull request 340 (`fix/05-closeout-deadline-test`), which is not a plan of this queue; see
  the precondition under Objective.
- Adjacent to: the security pipelines, the converter package and the benchmarking module, untouched.

## Hand-Off Command

```text
/land-spec .plan/orchestrator/cui-http-3-4-gateway-contract/plans/PLAN-06-final-cleanup.md
```

Append `effort=<level>` to name the effort. The queue row's lane is `runbook`.

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
