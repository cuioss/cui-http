envelope_version=1
sender_type=plan
sender_id=rb-04-client-cancellation-through-derived-futures
epic=cui-http-3-4-gateway-contract
kind=landing
created=2026-12-25T21:45:00Z

```landing-facts
schema=landing-facts/1
plan_id=rb-04-client-cancellation-through-derived-futures
epic=cui-http-3-4-gateway-contract
pr=#333
merge_state=merged
cleanup_owed=false
deliverables_total=3
deliverables_done=3
total_tokens=unknown
harness=claude
model=claude-fable-5-2
effort=not-named
plugin_version=0.1.2319
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=4
review_body_findings_handled=4
sonar_open_new_issues=0
```

# Landing PLAN-04: cancellation of a client exchange through a derived future

Pull request #333, merged through the merge queue as `162c935` (head `84acb96`). The runs of `main` that contain it
(`0966e85`: Maven Build, CodeQL, Scorecard) are green. Executor and lane were both 0.1.2319.

## Deliverables

1. **Probe, then restore or list: restored.** The new tests were run in detached checkouts of both commits (Java
   25.0.3). At `37b5626`, `cancel(true)` on a stage derived from `sendAsync` (five ways to derive) and from an
   `ETagAwareHttpAdapter` call ended the request; behind `ResilientHttpAdapter` it did not. At `e7f8093` it ended it
   nowhere. Restored without a new public type: `HttpHandler.sendAsync` returns a future of a private class
   `ExchangeFuture`, whose derived stages pass `cancel(true)` on to it; a package-private twin serves
   `ETagAwareHttpAdapter`, the controller of `ResilientHttpAdapter` and `HttpAdapter.withDeadline`. The redirect-hop
   cancellation of PLAN-03 is kept. Javadoc of `sendAsync` and of `HttpAdapter` (new section "Cancellation") says so.
2. **Tests for the cancellation of a redirected exchange: done.** `HttpHandlerCancellationTest` (19 tests) and
   `HttpAdapterCancellationTest` (49 tests): MockWebServer answers with a `302` to a plain socket that stalls. With
   `exchange.inFlight().set(hop)` removed the run failed (`cancellingAfterTheRedirectEndsTheSecondHop` among the
   failures in both classes); restored, it passes. An exchange cancelled before the redirect response arrives follows
   no redirect.
3. **Upgrade notes: done.** `doc/upgrade-notes.adoc` 3.4: the cancellation section covers derived stages; new sections
   "Every completion of the future of an exchange ends the request, not only `cancel(true)`" and "`cancel(true)` on a
   stage derived from the future of a `ResilientHttpAdapter` call stops the retry chain".

Done when: all five met. Gate: `verify -Ppre-commit` green at `84acb96`, 21944 tests, tree unchanged. Sonar at
`84acb96`: 0 open issues, 0 hotspots, quality gate OK, coverage of new code 100 %. No existing test file under
`cui-http-core/src/test/java/de/cuioss/http/client/` was changed.

## Hypotheses

- **Confirmed:** a future derived from the one the JDK client returns passes a cancellation on to the request. By a
  single-file probe on Java 25.0.3 and 27.0.1.1 (same result), and by the test run at `37b5626`. Precisely: only
  `cancel(true)`; `cancel(false)` and `orTimeout` on a derived stage do not reach the request. The comment the spec
  cites is at `HttpHandler.java` § `sendAsyncHop`.
- Expected surface: `ETagAwareHttpAdapter.java` and `HttpAdapter.java` were touched as supposed; in addition
  `ResilientHttpAdapter.java` and the new `adapter/ExchangeFuture.java`, and `doc/client-handlers-readme.adoc`.

## Findings

- In 3.3 only `cancel(true)` on the returned future ended the request; `cancel(false)`, `complete`,
  `completeExceptionally`, `orTimeout` and `completeOnTimeout` left it running (measured at `37b5626`). Since
  `e7f8093` every completion ends it. That is a behaviour change of PLAN-03 the notes did not list; it is listed now.
- In 3.3 a derived stage cancelled with `cancel(true)` was not a cancelled future: `isCancelled()` false, `join()`
  threw a `CompletionException` around the `CancellationException` (probe, Java 25 and 27). It is a cancelled future
  now; the notes say so.
- A cancellation right after the response headers can reach the server as a TCP reset and not as the end of the
  stream: 8 of 400 runs unloaded, 30 of 300 under load (probe of the local review). The new test server takes both as
  the end of a request. `HttpAdapterDeadlineTest` of PLAN-03 has the same server pattern but cancels after a deadline,
  when the headers are long read; it was left unchanged, as the spec requires.
- Sonar reports `java:S6665` (redundant `@NonNull`) on a top-level test class of a null-marked package that implements
  `ModuleDispatcherElement`, also for the annotation the interface declares on `supportedMethods()`; a nested class is
  not reported.

## Decisions taken without asking

- The restore goes beyond 3.3 for `ResilientHttpAdapter` and `HttpAdapter.withDeadline`, so that one rule holds for
  every future of the library a caller can hold. Listed in the upgrade notes under its own heading.
- `ETagAwareHttpAdapter` now completes a future of its own; a call ended through a derived stage leaves it cancelled,
  and a cancelled exchange is neither classified nor logged (before: an ERROR record and a failure result of category
  `CONFIGURATION_ERROR`, read from the code, not measured at 3.3).
- Two classes `ExchangeFuture` (private in `HttpHandler`, package-private in the adapter package) instead of one
  public class: the spec asks for a restore without a new public type.
- `cancel(true)` on a derived stage completes that stage first and cancels the call after it; documented in the
  Javadoc. The other order would make the stage report a failure and not a cancellation.
- Commit trailers: the one of `resolve` and the attribution lines of the session.
- Merged on CodeRabbit's review of `ce933a2` (`review_complete_after_handling`). `377485a` was read by CodeRabbit
  only for its reply to my answers, not in a full review; `84acb96` (a test helper restructured for Sonar) no reviewer
  saw. Sourcery did not review: its monthly allowance of lines is used up.
- CodeRabbit offered a follow-up issue for the residue below; declined, the point is here.
- `review-gate` counted 0 review-body findings; my count is 4 (two architecture findings, two additional comments),
  all answered in one comment on the pull request. Its `--disposition` lines were refused as unparsable
  (`disposition_unparsable`), so the comment is the record.

## Questions asked

None.

## Residue

- The teardown of an exchange is a completion callback, registered first and therefore run last: what a caller chained
  to the returned future, or to a derived stage, runs before the request is told to stop, and a callback that blocks
  delays it. This held for a direct cancellation since PLAN-03 already. Making the teardown independent of dependents
  (in `cancel`/`complete` of the future itself) is a change of its own.
- The upgrade notes do not say what the future of an `ETagAwareHttpAdapter` call yielded in 3.3 after a derived stage
  was cancelled; it was not measured.
- Runbook: the two `--disposition` forms I tried were refused, although they follow the pattern the runbook gives.
- Build queue: three sessions shared the machine; my builds waited about 55 minutes in the queue in total.
