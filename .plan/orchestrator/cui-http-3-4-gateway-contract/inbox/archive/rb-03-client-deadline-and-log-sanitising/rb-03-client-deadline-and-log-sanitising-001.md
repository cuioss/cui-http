envelope_version=1
sender_type=plan
sender_id=rb-03-client-deadline-and-log-sanitising
epic=cui-http-3-4-gateway-contract
kind=landing
created=2026-12-25T17:27:27Z

```landing-facts
schema=landing-facts/1
plan_id=rb-03-client-deadline-and-log-sanitising
epic=cui-http-3-4-gateway-contract
pr=#327
merge_state=merged
cleanup_owed=false
deliverables_total=5
deliverables_done=5
total_tokens=unknown
harness=claude
model=claude-fable-5-2
effort=not-named
plugin_version=0.1.2316
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=8
review_body_findings_handled=8
sonar_open_new_issues=0
```

## Deliverables

Pull request: #327, merged through the merge queue as `e7f8093` on `main`. Head at the merge: `81c42e7`.

1. **Deadline for the whole exchange** — done. `HttpAdapter.withDeadline(future, Duration)` and a `Duration` variant of each of the 14 `*Blocking` methods (additive, `@since 3.4`). On expiry the exchange is cancelled and the caller gets `HttpResult.failure(..., HttpTimeoutException, NETWORK_ERROR)`. A `*Blocking` variant rejects a non-positive deadline before it sends.
2. **What the read timeout covers** — done, with the measured behaviour: Javadoc of `HttpHandler` (class, `requestBuilder()`, builder `readTimeoutSeconds`) and of `HttpAdapter` ("Blocking and interruption").
3. **Sanitised failure text** — done. HTTP-114, HTTP-200 and the failure result; the same pattern in HTTP-106, HTTP-107, HTTP-108, HTTP-117, HTTP-201. A logged target drops query string, fragment and user information (also HTTP-115, HTTP-116).
4. **Tests** — done. `HttpAdapterDeadlineTest` (MockWebServer, stalled body), `HttpAdapterDeadlineContractTest`, `ETagAwareHttpAdapterFailureTextTest`, `HttpHandlerFailureTextTest`. No existing test file changed.
5. **Documentation and upgrade notes for 3.4** — done. `doc/client-handlers-readme.adoc`, `doc/http-result-pattern.adoc`, `doc/LogMessages.adoc`, `doc/upgrade-notes.adoc` (section 3.4).

Evidence at the final head `81c42e7`: `verify -Ppre-commit` green with 20870 tests and no rewrite; CI green on Java 25 and 27; Sonar 0 open issues, 0 hotspots, quality gate OK, coverage of new code 97.8 %.

## Hypotheses

- **The read timeout bounds the headers only** — confirmed up to Java 25, refuted from Java 26. Probe against a raw socket (request timeout 1 s, body stalls): Java 25.0.3 still waiting after 4 s; Java 26.0.2 and 27.0.1 fail after about 1 s with `HttpTimeoutException`. Code: `HttpHandler.requestBuilder()` sets `HttpRequest.Builder.timeout`. CI builds on 25 and 27, so the "no deadline" test exists in two forms (`@EnabledForJreRange`), and the Javadoc and documents state both.
- **A failure message can carry a target with its query string** — confirmed at base: `RedirectNotAllowedException.java:97-98`, `HttpHandler.java:739-740`, also HTTP-117 at `HttpHandler.java:863`.
- **`ResilientHttpAdapter` logs no remote failure text** — confirmed at base: `ResilientHttpAdapter.java:326,397,416,427,434,442`. The file is unchanged.
- **Expected surface**: `ResilientHttpAdapter.java`, `HttpLogMessages.java` and `HttpErrorCategory.java` were not changed; `adapter/package-info.java` was (one sentence on timeouts).

## Findings

- A cancellation of the future of `HttpHandler.sendAsync`, or of an adapter call, did not reach the request of a redirect hop: the futures were derived from the JDK future of the first request only (measured: a cancel did reach the first request). Fixed: the handler completes its own future and cancels the hop in flight. Listed as a behaviour change in the upgrade notes.
- From Java 26 the JDK client wraps a failure of a body subscriber that is no `IOException` in an `IOException`; such a failure is then reported as HTTP-114 and no longer as HTTP-200. Found by the first CI run on Java 27 (a test of this plan failed there, fixed in `6f59afc`). No change of the library followed; the adapter's classification is unchanged.
- The JDK 25 timer (`DelayScheduler`) adds a delay to the current nano time without guarding the sum; `withDeadline` caps the delay at half the range.
- A JDK client closes a selector-registered channel in two steps: the peer reads the end of the stream while a write to it still succeeds for a moment. A write probe through MockWebServer is therefore no reliable sign of a released connection.

## Decisions taken without asking

- Shape of the API: a static `withDeadline` plus blocking variants, per call; no adapter setting and no deadline per attempt of `ResilientHttpAdapter`.
- `HttpHandler.sanitizeForMessage` made public (additive) so that the adapter package can use it; new package-private `HttpHandler.targetForMessage`.
- Same-pattern fixes beyond the three places the spec names: HTTP-106, HTTP-107, HTTP-108, HTTP-115, HTTP-116, HTTP-117, HTTP-201; user information removed from a logged target.
- The release of the connection is asserted on a raw `ServerSocket`, not on MockWebServer (see Findings); the stall tests use MockWebServer as the spec asks.
- The timeout message names the deadline as a `Duration` (`PT5S`), not in milliseconds, so that a deadline below a millisecond is not shown as 0.
- Promises narrowed after the review instead of adding a lock around the submission of a hop or an attempt: a hop or attempt being started at the very moment of a cancellation may still go out and is cancelled at once. `ResilientHttpAdapter` unchanged.
- Temurin JDK 26 and 27 were downloaded into the session scratchpad for the probes (checksums compared with the Adoptium API); nothing of them is in the repository.
- `executor-skew`: executor 0.1.2316, lane 0.1.2317; continued under the owner's decision of 2026-12-22.
- `origin/main` moved once (`d7087de`, workflow versions and the runbook); merged as `81c42e7`, gates passed again at that head.
- Commits no reviewer saw: `41a1db0` (the fixes for the CodeRabbit review of `6f59afc`) and the merge commit `81c42e7`. CodeRabbit is `review_complete_after_handling`; its review of `6f59afc` is on record and it confirmed the fix in the one thread it answered.
- `review-gate` reported 0 review-body findings; my count is 8 (4 architecture findings, 4 further comments), all answered in one comment on the pull request.
- Sourcery did not review: its monthly allowance is used up (optional reviewer).

## Questions asked

None.

## Residue

- `HttpHandlerRedirectTest.java:370` still calls `sanitizeForMessage` package-private in a comment; the spec forbids a change of an existing test.
- A response converter whose body handler hands out a stream (`BodyHandlers.ofInputStream()`) ends the exchange with the headers; reading that stream is outside the deadline. Documented, not changed.
- `getBlocking(null)` and its siblings with a `null` literal as last argument no longer compile (ambiguous between `Map` and `Duration`); in the upgrade notes.
- Two branches of `HttpHandler` are not reached by a test (a cancellation between two steps of one thread): the cancel after the publication re-check in `sendAsyncHop`, and the skipped redirect in `continueAfterHop`.
- The code examples of `doc/http-result-pattern.adoc` pass the cause to the logger as a throwable; the page now says that this text is not neutralised. Whether the logging configuration should neutralise it is open.
- Runbook: the spec path given in the call does not exist in the main checkout (the spec is in the ledger worktree; `resolve` names it). The first `verify -Ppre-commit` ended as `timeout` at the 300 s floor on a loaded machine. The build server has one slot for all sessions; builds of this run waited up to 26 minutes in its queue. A pipe that filtered the output of a build call hid its `job_id`; it was read from the journal of the build server.
