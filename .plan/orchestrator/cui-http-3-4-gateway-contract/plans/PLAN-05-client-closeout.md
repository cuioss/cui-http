# PLAN-05: Client closeout for 3.4: cancellation edge cases, failure text, tests and notes

epic: cui-http-3-4-gateway-contract
workstream: WS-02

> Staged plan spec — one shippable unit of work, implemented through `/land-spec` (runbook lane).
> This spec is SELF-SUFFICIENT: the emitted command is a one-line pointer and carries no brief.
> See `persona-plan-orchestrator/standards/orchestration-model.md` for the tier and hand-off contract.

## Objective

Close, before 3.4 is cut, the minor points the readings of the merged PLAN-03 (pull request 327) and PLAN-04
(pull request 333) left in `de.cuioss.http.client`. None is a blocker; each is a place where the code does
something other than its own Javadoc or the 3.4 upgrade notes say, or where a remote-chosen text reaches a
log line or a result unsanitised. The epic's ledger is not read after it is archived, so what this plan does
not take up is dropped.

## Deliverables

1. **Cancellation and deadline edge cases.** Make the code keep the rules its Javadoc states:
   (a) `cancel` on a derived stage that is already done or cancelled leaves the exchange alone, so
   `d.cancel(false); d.cancel(true)` does not end the request and its sibling stages;
   (b) `cancel(false)` on a derived stage handed to `withDeadline` does not end the request, because only
   `cancel(true)` reaches the exchange;
   (c) `cancel` on an exchange future cannot re-enter itself when the reference to the call in flight still
   names the future itself;
   (d) when the exchange completes at the moment the deadline fires, the finished outcome wins and is not
   replaced by the timeout failure;
   (e) a call the caller gave up while the converter runs is not logged as HTTP-114 or HTTP-200.
   Where a rule cannot be kept without a new public type, state the actual behaviour in the Javadoc and in the
   upgrade notes instead, and say so in the pull request.
   - Skills: pm-dev-java:java-core, pm-dev-java:javadoc, pm-dev-java-cui:cui-http
   - Persona: implementer
2. **Failure text.** (a) The text of a refused redirect keeps its reason when source and target are long: the
   parts are sanitised and cut one by one, not the composed message as a whole. (b) A caller header value the
   JDK rejects (a CR or LF in it) does not appear in HTTP-201 or in the failure result. (c) The sanitiser
   also neutralises U+2028, U+2029 and the bidirectional control characters, and never cuts between the two
   halves of a surrogate pair. (d) An ETag from a response is sanitised before it is written at DEBUG.
   (e) DEBUG lines and exception messages built in `HttpHandler` carry the URI without user information and
   query, through the existing helper.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java-cui:cui-logging
   - Persona: security-expert
3. **Tests, documents and notes.** (a) Add the missing assertions: the argument of HTTP-116, the guard that an
   exchange cancelled before the redirect response follows no redirect, and a derived stage passed to
   `withDeadline`. (b) In the client test files, replace `lombok.NonNull` by the JSpecify annotation and check
   log lines with `assertLogMessagePresentContaining`. (c) Use `xref:` for the cross-references in
   `doc/LogMessages.adoc` and `doc/client-handlers-readme.adoc`. (d) State in the Javadoc of `HttpAdapter` and
   in the 3.4 upgrade notes: what an `ETagAwareHttpAdapter` call yielded in 3.3 after a derived cancel; that
   the deadline lies outside a retrying adapter, so a timeout is never retried; that a cancel reaches the
   call the stage was derived from and not a call started inside the chain (`thenCompose`); and that the
   teardown runs after the caller's own callbacks on the returned future, so a blocking callback delays it.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing, pm-dev-java-cui:cui-http-testing, pm-documents:ref-asciidoc
   - Persona: module-tester

**Done when:**

- A test runs `d = adapter.get().thenApply(f); d.cancel(false); d.cancel(true)` against a stalled body and
  shows a sibling stage still completes with the response; it fails at `36b4ac2` and passes at the head. Or
  the Javadoc and the upgrade notes state the behaviour, and the pull request says why.
- A test passes a derived stage to `withDeadline`, calls `cancel(false)` on it and shows the request ran on;
  fails at `36b4ac2`, passes at the head, or is stated as above.
- A test completes an exchange and fires the deadline together and never observes a timeout failure in place
  of the finished result over 200 repetitions.
- A refused redirect whose source and target together exceed 300 characters yields a failure text that still
  names the reason; fails at `36b4ac2`, passes at the head.
- A request with a header value containing a line feed yields a failure text and an HTTP-201 line that do not
  contain the value; fails at `36b4ac2`, passes at the head.
- `sanitizeForMessage` returns no U+2028, U+2029 or bidirectional control character and no unpaired
  surrogate for an input that carries a supplementary character across the cut; fails at `36b4ac2`.
- No file under `cui-http-core/src/test/java/de/cuioss/http/client/` imports `lombok.NonNull`.
- Every existing test under `cui-http-core/src/test/java/de/cuioss/http/client/` holds; a changed assertion is
  named in the pull request with its reason.
- The quality gate and the full verify (`verify`, not only `verify -Ppre-commit`) are green, and the tree
  carries no unattributed gate churn.
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to review.
  A failed read is recorded as `unknown`, never as `0`.

## Standing Constraints

- Target version is 3.4; this plan does not cut the release, and 3.4 is not cut before it landed.
- The published API grows additively (ADR-0008); no new public type. No new dependency. Build through the
  executor only.
- Logging through `CuiLogger` and `LogRecord` only; no log identifier changes its meaning.
- Tests: JUnit 5, CUI generators and MockWebServer, no Mockito, PowerMock or Hamcrest. A test that waits uses
  short limits and never sleeps longer than five seconds. Java 25 and Java 27 both build in CI; a test whose
  outcome differs between them is split by `@EnabledForJreRange`.
- Sonar: an open finding is fixed in a pushed commit, or dismissed only on the operator's selection.

## Claim Labels

- OBSERVED: `cancel` of the package-private exchange future calls `super.cancel` and then cancels the call in flight whenever `super.cancel` returned true, which it also does for a stage that is cancelled already — read at `cui-http-core/src/main/java/de/cuioss/http/client/adapter/ExchangeFuture.java` § `cancel` (lines 70-75)
- OBSERVED: the private twin in the handler does the same — read at `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java` § `ExchangeFuture.cancel` (lines 714-741)
- OBSERVED: `withDeadline` calls `exchange.cancel(true)` from the completion of the bounded future — read at `cui-http-core/src/main/java/de/cuioss/http/client/adapter/HttpAdapter.java` § `withDeadline` (lines 594-603)
- OBSERVED: the adapter decides by `exchange.isCancelled()` whether a failed call is logged — read at `cui-http-core/src/main/java/de/cuioss/http/client/adapter/ETagAwareHttpAdapter.java` § `executeAsyncRequest` (line 765)
- OBSERVED: the teardown is registered by `whenComplete` on the returned future before the caller can chain — read at `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java` § `sendAsync` (line 692)
- OBSERVED: `sanitizeForMessage` cuts with `substring` at a fixed length — read at `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java` § `sanitizeForMessage` (lines 955-958)
- OBSERVED: nine client test files import `lombok.NonNull` — read at `cui-http-core/src/test/java/de/cuioss/http/client/adapter/HttpAdapterDeadlineTest.java` (line 28) and its siblings
- HYPOTHESIS: the timer branch of `withDeadline` completes the bounded future with the timeout failure without reading whether the exchange had finished — confirm/refute at `cui-http-core/src/main/java/de/cuioss/http/client/adapter/HttpAdapter.java` § `withDeadline` (verify-at-outline)
- HYPOTHESIS: the adapter sanitises the whole text of a `CompletionException`, so a long refused redirect loses its reason at the cut; the JDK's text for an invalid header value carries the value into HTTP-201; a response ETag is written unsanitised at DEBUG — confirm/refute at `cui-http-core/src/main/java/de/cuioss/http/client/adapter/ETagAwareHttpAdapter.java` § `executeAsyncRequest` and the cache methods (verify-at-outline)
- HYPOTHESIS: DEBUG lines and exception messages in the handler carry the full URI with user information and query — confirm/refute at `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java` § the `LOGGER.debug` calls and the request-building methods (verify-at-outline)
- HYPOTHESIS: HTTP-116 has no test that asserts its argument, and the guard that stops a cancelled exchange from following a redirect has no test of its own — confirm/refute at `cui-http-core/src/test/java/de/cuioss/http/client/handler/` (verify-at-outline)

## Expected Surface

- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/client/adapter/ExchangeFuture.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/client/adapter/HttpAdapter.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/client/adapter/ETagAwareHttpAdapter.java`
- HYPOTHESIS: `cui-http-core/src/main/java/de/cuioss/http/client/adapter/ResilientHttpAdapter.java`
- OBSERVED: `cui-http-core/src/test/java/de/cuioss/http/client/`
- OBSERVED: `doc/LogMessages.adoc`
- OBSERVED: `doc/client-handlers-readme.adoc`
- OBSERVED: `doc/upgrade-notes.adoc` [append]

## Dependencies and Sequencing

- Depends on: none
- Overlaps with: PLAN-06 on `doc/upgrade-notes.adoc` only (appended); no shared source or test file.
- Adjacent to: the security and forwarded packages, untouched.

## Hand-Off Command

```text
/land-spec .plan/orchestrator/cui-http-3-4-gateway-contract/plans/PLAN-05-client-closeout.md
```

Append `effort=<level>` to name the effort. The queue row's lane is `runbook`.

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
