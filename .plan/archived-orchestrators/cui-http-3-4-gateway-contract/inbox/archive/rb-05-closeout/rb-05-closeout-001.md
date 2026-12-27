envelope_version=1
sender_type=plan
sender_id=rb-05-closeout
epic=cui-http-3-4-gateway-contract
kind=landing
created=2026-12-26T15:16:39Z

```landing-facts
schema=landing-facts/1
plan_id=rb-05-closeout
epic=cui-http-3-4-gateway-contract
pr=#339
merge_state=merged
cleanup_owed=false
deliverables_total=6
deliverables_done=6
total_tokens=unknown
harness=claude
model=claude-fable-5-2
effort=not-named
plugin_version=0.1.2339
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=7
review_body_findings_handled=7
sonar_open_new_issues=0
```

# Landing: PLAN-05 closeout for 3.4

Pull request #339 (`fix/05-closeout`), merged through the merge queue as `365bc92`. Final head `cf19963`. One pull
request, no split. At that head: `verify -Ppre-commit` green with 23795 tests and no rewrite, all checks green (Java 25
and 27), Sonar 0 open issues and 0 hotspots (analysis revision = head), coverage on new code 95.3 %.

## Deliverables

1. **Cancellation and deadline edge cases** - done. `ExchangeFuture.cancel` (adapter and the one inside `HttpHandler`)
   reaches the request only from the call that ended the stage; `withDeadline` delivers a finished outcome where the
   deadline fires. Tests: `HttpAdapterCancellationTest.cancellingCancelledDerivedStageLeavesTheRequest`,
   `cancellingDerivedStageUnderADeadlineWithoutInterruptLeavesTheRequest`,
   `HttpAdapterDeadlineContractTest.finishedOutcomeWinsOverTheDeadlineThatFiresWithIt` (200 repetitions),
   `ExchangeFutureTest.cancellationThatDidNotEndTheStageLeavesTheCall`.
2. **Failure text** - done. A refused redirect keeps its reason, a rejected header value is not reported,
   `sanitizeForMessage` replaces line separators, bidirectional controls and unpaired surrogates, and
   `targetForMessage` names a target only as far as its authority is certain.
3. **Tests, documents and notes (client)** - done. No `lombok.NonNull` under `.../client/` tests, LogAsserts where it has
   the assertion, HTTP-116 and the redirect guard tested, 3.3 behaviour stated from a probe on the 3.3 sources.
4. **Header fold and forwarded families** - done. `isOtherSpellingOfAny` reads every managed name; new accessor
   `ForwardedResolverConfig.managedHeaderNames()`; the recipe in `doc/forwarded-header-resolution.adoc` is bound to the
   lines the test runs.
5. **Path pipeline** - done. A blocked segment that carries a path parameter is found where `allowPathParameters` admits
   one; `validateWirePath` documents and tests `PATH_TOO_LONG` for a folded form.
6. **Documents and upgrade notes** - done.

## Hypotheses

- H1 (timer branch of `withDeadline` reports the timeout without reading the exchange): confirmed,
  `client/adapter/HttpAdapter.java:589-596` at `36b4ac2`.
- H2a (adapter sanitises the whole text, a long refused redirect loses its reason): confirmed,
  `client/adapter/ETagAwareHttpAdapter.java:772`.
- H2b (JDK text of a rejected header value reaches HTTP-201): confirmed by a run.
- H2c (response `ETag` written unsanitised at DEBUG): confirmed, `ETagAwareHttpAdapter.java:1143` and `674-675`.
- H3 (messages of `HttpHandler` carry the full URI): confirmed, `client/handler/HttpHandler.java:1506, 1523, 1570,
  1580-1592, 1654, 1667`.
- H4 (HTTP-116 argument and the redirect guard untested): confirmed. The HTTP-116 test passes on the old code (a missing
  assertion, no defect); the guard test fails with the guard removed.
- H5 (no accessor for the managed header names): confirmed, `forwarded/ForwardedResolverConfig.java`.
- H6 (block list compares whole segments): confirmed, `security/validation/PatternMatchingStage.java:628-633`.
- H7 (`strict()`: `validate` accepts, `validateWirePath` rejects with `PATH_TOO_LONG`): confirmed by probe and test,
  input `/` + `%EF%B7%BA` x 11.
- Corrected premise: the existing 3.4 note "in 3.3 the JDK client completed it exceptionally" held for the handler only.
  A probe on the 3.3 sources showed the adapter's call completing normally with a failure result; the note says so now.

## Findings

- Gate-2 review (fresh agent) before the first full build: 11 findings, among them a wrong statement about
  `deFactoPrecedence` (three cases the tie-breaker does not reach) and a URL string that is no URI leaking through the
  message of the URI parser. All fixed in `ce56055`.
- First Sonar read (at `8ab2fe7`): 4 findings, all caused by my review fixes (a method inserted between a Javadoc
  comment and its method: 2x `java:S8491`, 2x `java:S3398`). Fixed in `0166d59` / `613916f`.
- CodeRabbit on `8ab2fe7`: 3 threads and 4 findings in the review body, all held, fixed in `613916f`:
  cancellation not atomic (race of `isDone()` and `cancel`), a credential in a target without `//`, delivery of a
  finished outcome left to a callback, tests not derived from the enum, a Javadoc claim about presets.
  `review-gate` parsed these 4 body findings (2 "minor", 2 "additional").
- Second fresh-agent review, of `8ab2fe7..613916f` (CodeRabbit was rate-limited): 1 major (the `@` test ran behind the
  query cut: `user:se?cret@host` named `user:se`, a regression of `613916f`), 3 minor, 6 nits. Fixed in `a4b83bc`,
  together with a password that holds an unescaped `/`.
- Sonar at `a4b83bc`: 1 finding (`java:S6353` on the new pattern), fixed in `8251bb2`.
- CodeRabbit on `58e2b34` (it started on its own after a push): 1 thread and 3 findings in the review body and the
  summary comment. The thread held: a `//` further on in a target without an authority was read as the opening of one,
  so `https:user:secret@host//x` kept the credential - a regression of my `a4b83bc`. Fixed in `cf19963`; CodeRabbit
  verified the fix in the thread and resolved it. The body findings: the same defect as an architecture finding, a
  Javadoc sentence on blocking callbacks and the deadline (added), and deriving the preset test from the
  configurations (partly taken, answered).
- Body findings: my count is 7 (4 + 3). `review-gate` counted 6: it did not parse the architecture finding of the
  second summary comment. All 6 carry a disposition; the seventh is answered in the comment on the pull request.
- CodeQL: alert 97 (spurious `@param`) fixed; alerts 98 and 99 to 102 see Residue.

## Decisions taken without asking

- **Commit no reviewer bot reviewed**: `cf19963`, the fix for CodeRabbit's last finding. CodeRabbit reviewed `8ab2fe7`
  and `58e2b34`; it is `review_complete_after_handling`, the spec asks for no review of the final head, and its account
  limit (one review an hour, shared with three other sessions) was used up. It read `cf19963` when it verified the fix
  in the thread, which is no review on record.
- Before I knew that CodeRabbit would review again, I had a fresh reviewing agent read `8ab2fe7..613916f` instead of
  merging on the review of `8ab2fe7`. It found the regression named under Findings.
- The gate's last rewrite (`58e2b34`, indentation of four `@CsvSource` rows, `git diff -w` empty) was committed without
  a further build, by the whitespace rule, although the lines hold string literals: the change is in front of them.
- D1: the stage is ended with `completeExceptionally(new CancellationException())` behind an `isDone()` read; only the
  call that ended it cancels the request. A finished stage takes `super.cancel`.
- D1: a finished outcome is delivered on the timer thread where the deadline fires (stated in the Javadoc).
- D2a: the adapter takes the message of `RedirectNotAllowedException` as it is (its parts are cut one by one).
- D2b: a rejected header value is named by its header alone; the JDK exception is not kept as cause.
- D2c: the bidirectional set is the one the spec lists; zero-width characters are not replaced.
- D2e, widened three times by review: an authority is recognised right behind the scheme only. A target without one
  that holds an `@` (query and fragment included) is named by its scheme alone, also `mailto:someone@example.org`; a
  target whose authority is empty, is no host with an optional port of digits, or is ended by `?` or `#` is named by
  its opening alone where an `@` follows, so `https://host?mail=a@b.example` is named `https://`.
- D3: hand-written log lookups stay only where LogAsserts has no assertion (absence, counted lines).
- D3: `blockingCallback...` pins the JDK's LIFO order of dependents; the redirect-guard test depends on the JDK asking
  the proxy selector synchronously. Both verified on Java 25 locally and by the Java 27 build of CI.
- D4b: new accessor `managedHeaderNames()` (additive, forwarded package). D4c: the precedence is stated, not rejected.
- D5e: segments are compared without their path parameter only when `allowPathParameters` is true; extra upgrade-note
  entry `u34-blocked-segment-parameter`, a Risks line in ADR-0030, a row in `NfkcFoldClaimInvariantTest`.
- Commit trailer: the session's attribution lines only; the plan-marshall trailer of `resolve` is not added.
- The local `verify -Pcoverage` was dropped: Sonar measured the coverage on new code (93.5 %, then 95 %).
- No builder-level test of `url(URL)` with a URL without authority: it needs a deprecated `URL` constructor, which is
  a suppression. A row of `targetIsReportedWithoutQueryAndFragment` stands for it.
- The gate's rewrite `throws IOException` -> `throws Exception` in a test was kept as the gate wrote it.
- Nit of the second review not done: a marker for left-out text (`x-app:…`) in a scheme-only name.
- Executor: 0.1.2319 against lane 0.1.2339 at the start; regenerated on the user's answer.

## Questions asked

- Executor skew of 20 versions at setup. Answer: "regenerate and continue".

## Residue

- **Code-scanning alerts 98 and 99 to 102 were left open** for the maintainer; I answered and resolved their threads and
  dismissed nothing. All five are false positives. Alert 98 (`java/internal-representation-exposure` on
  `ForwardedResolverConfig.managedHeaderNames()`) has the shape of alerts 94 to 96, which the maintainer's account
  dismissed. Alerts 99 to 102 (`ETagAwareHttpAdapterFailureTextTest`: a parameter "unused", three variables "never
  read") name values that are read in the lines below, inside the lambdas of `assertAll`; they appeared with the
  analysis of `58e2b34` on a file unchanged since `8ab2fe7`. The runbook has a rule for Sonar findings and none for
  CodeQL alerts.
- A target that does not start with its scheme and holds no `//` (` https:user:secret@host/x` with a blank in front) is
  named as it is. The builder puts `https://` in front of such a string, so its messages are covered; a `Location`
  value of that shape is not.
- My last full build started while a build of another session ran: the look for running builds and the build were one
  command, so nothing stopped it. Both ended green.
- `targetForMessage` cannot tell `https://user:1234/x@host/path` (a password of digits with a `/`) from host, port and
  path; it is named as it is. Zero-width characters pass `sanitizeForMessage`.
- Sourcery did not review: the monthly allowance of the account is used up.
- Java 27 was verified by CI only; the local JDK is 25.
- D1(c), the re-entry guard `pending != this`, has no deterministic test (the window is inside the JDK); a two-thread
  race test and a re-entrant callback test cover it.
- Runbook: see the message to the user (what the run taught).
