# PLAN-03: An overall deadline for a client exchange, and sanitised failure text in the client log

epic: cui-http-3-4-gateway-contract
workstream: WS-02

> Staged plan spec — one shippable unit of work, implemented through `/land-spec` (runbook lane).
> This spec is SELF-SUFFICIENT: the emitted command is a one-line pointer and carries no brief.
> See `persona-plan-orchestrator/standards/orchestration-model.md` for the tier and hand-off contract.

## Objective

Close two gaps of the HTTP client packages that the Token-Sheriff quality review of 2026-12 traced to this
library. A blocking call waits without a bound, and the configured read timeout is said to cover the wait for
the response headers only; a server that sends the headers and then stops sending the body therefore holds the
calling thread for good, and a consumer has no call that gives up. And the adapter writes the message of a
failed exchange into its own log records and into the failure result as it arrived, although the same library
already has a function that bounds and neutralises such text. This plan adds a bounded wait and cleans the text
in cui-http 3.4.

## Deliverables

1. **A deadline for the whole exchange.** Add, additively, a way to bound one exchange from send to the fully
   read body: a blocking variant of each `*Blocking` call that takes a time limit, and the same limit for the
   asynchronous calls. When the limit passes, the in-flight request is cancelled and the caller gets a failure
   that names a timeout and is classified as a network error, so a retrying adapter treats it like any other
   lost exchange. The existing calls keep their behaviour.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety, pm-dev-java:javadoc, pm-dev-java-cui:cui-http
   - Persona: implementer
2. **Say what the read timeout covers.** State in the Javadoc of `HttpHandler` and its builder, and in the
   section "Blocking and interruption" of `HttpAdapter`, which part of an exchange `readTimeoutSeconds` bounds
   and that a call without a deadline can wait without end when a body stalls. Write what the probe of
   deliverable 4 shows, not what this spec assumes.
   - Skills: pm-dev-java:javadoc
   - Persona: documenter
3. **Sanitised failure text.** Pass the message of a failed exchange through the existing bounding and
   neutralising function before it reaches the log records HTTP-114 and HTTP-200 and the message of the failure
   result, so control characters are replaced and the length is bounded at all three places. Where the text can
   carry a request or redirect target, leave its query string out.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java-cui:cui-logging
   - Persona: security-expert
4. **Tests.** A MockWebServer test with a response whose body stalls after the headers: the call with a
   deadline returns a timeout failure within the limit and the connection is released; the call without one is
   shown still waiting after the read timeout has passed. A test that a failure message with escape, bell,
   carriage return and line feed characters and an over-long text arrives neutralised and bounded in HTTP-114,
   in HTTP-200 and in the failure result.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing, pm-dev-java-cui:cui-http-testing
   - Persona: module-tester
5. **Documentation and upgrade notes for 3.4.** Describe the deadline in `doc/client-handlers-readme.adoc` and
   `doc/http-result-pattern.adoc`, add both changes to the 3.4 section of `doc/upgrade-notes.adoc`, and bring
   the entries for HTTP-114 and HTTP-200 in `doc/LogMessages.adoc` in line with the sanitised text.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter

**Done when:**

- Against a server that sends the headers and then no body, a blocking GET with a deadline of one second
  returns a failure naming a timeout in under three seconds; the test fails at `37b5626` (no such call) and
  passes after.
- The same test shows a blocking GET without a deadline still waiting two seconds after the read timeout of
  one second has passed; if it does not, the first claim under Claim Labels is refuted and deliverable 2 states
  the measured behaviour instead.
- A failure message containing `\u001b`, `\u0007`, `\r` and `\n` appears in HTTP-114, in HTTP-200 and in
  `HttpResult` without any of these characters; the test fails at `37b5626` and passes after.
- Every existing test under `cui-http-core/src/test/java/de/cuioss/http/client/` holds at `37b5626` and after,
  unchanged.
- The quality gate and the full verify are green, and the tree carries no unattributed gate churn.
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to review,
  with the rules left open named. A failed read is recorded as `unknown`, never as `0`.

## Standing Constraints

- Target version is 3.4; this plan does not cut the release.
- The published API grows additively (ADR-0008). The changed text of HTTP-114, HTTP-200 and the failure message
  is a behaviour change and is listed in the upgrade notes.
- No new dependency. Build through the executor only.
- Logging through `CuiLogger` and `LogRecord` only; a changed record keeps its identifier.
- Tests: JUnit 5, CUI generators and MockWebServer, no Mockito, PowerMock or Hamcrest. A test that waits uses
  short limits and never sleeps longer than five seconds.
- Sonar: an open finding is fixed in a pushed commit, or dismissed only on the operator's selection, recorded
  as `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. An `undecidable` read blocks the merge.

## Claim Labels

- HYPOTHESIS: the read timeout bounds the wait for the response headers only, so a body that stalls after them is not bounded — confirm/refute at `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java` § `requestBuilder` and `sendAsync`, with the stalled-body test of deliverable 4 (verify-at-outline)
  - verdict: corroborated | checked_at: e7f8093 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: holds up to Java 25 (HttpHandler.java:519, JDK 25 cancels the timer before the body); the lane measured the body covered from Java 26, not re-measured here
- OBSERVED: every `*Blocking` call waits with `future.get()` and no time limit — read at `cui-http-core/src/main/java/de/cuioss/http/client/adapter/HttpAdapter.java` § `await` (line 434)
  - verdict: corroborated | checked_at: e7f8093 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: base HttpAdapter.java:434 await uses future.get() with no limit
- OBSERVED: the read timeout is applied as the request timeout of the JDK request builder and nowhere else — read at `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java` § `requestBuilder` (line 484)
  - verdict: corroborated | checked_at: e7f8093 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: requestBuilder is the only place the timeout is applied (HttpHandler.java:519 on main, 484 at base)
- OBSERVED: HTTP-114 and HTTP-200 are written with `throwable.getMessage()` as it arrived, and the failure result carries the same text — read at `cui-http-core/src/main/java/de/cuioss/http/client/adapter/ETagAwareHttpAdapter.java` § the `exceptionally` handler (lines 743-749)
  - verdict: corroborated | checked_at: e7f8093 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: base ETagAwareHttpAdapter.java:743-749 wrote throwable.getMessage() raw; re-read
- OBSERVED: a function that bounds a value and replaces control characters exists and is package-private to the handler package — read at `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java` § `sanitizeForMessage` (line 767)
  - verdict: corroborated | checked_at: e7f8093 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: base HttpHandler.java:767 package-private; public since e7f8093 at line 864
- OBSERVED: Token-Sheriff findings VS-1, VS-33 and CL-2 (a stalled body holds the caller, probe on Java 25) and VS-10 (control characters and a full redirect target in the log, also written by this library first) name these gaps — read at Token-Sheriff `doc/quality-report/code-review-validation.adoc` § `VS-1`, `VS-10`, `VS-33`, `doc/quality-report/code-review-client.adoc` § `CL-2` and `doc/quality-report/adversarial-verification.adoc` rows `VS-1`, `VS-10`, revision `ea244474`
  - verdict: corroborated | checked_at: e7f8093 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read by the orchestrator in Token-Sheriff doc/quality-report at ea244474 when the spec was staged; the cui-http statements were removed there by PR 1057
- HYPOTHESIS: a failure message can carry a redirect or request target including its query string — confirm/refute at `cui-http-core/src/main/java/de/cuioss/http/client/handler/RedirectNotAllowedException.java` § constructor (line 97) (verify-at-outline)
  - verdict: corroborated | checked_at: e7f8093 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: base RedirectNotAllowedException.java:97-98 embeds source and target with their query strings
- HYPOTHESIS: `ResilientHttpAdapter` logs no remote failure text of its own, so the three places of deliverable 3 are all there are — confirm/refute at `cui-http-core/src/main/java/de/cuioss/http/client/adapter/ResilientHttpAdapter.java` § every `LOGGER` call (verify-at-outline)
  - verdict: contradicted | checked_at: e7f8093 | by: cui-http-3-4-gateway-contract/analyze | rescoped: no | evidence: ResilientHttpAdapter logs no remote text, but the three places were not all: HTTP-108, HTTP-201, HTTP-106/107 also wrote exception text (ETagAwareHttpAdapter.java:708, 684); fixed in e7f8093

## Expected Surface

- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/client/adapter/HttpAdapter.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/client/adapter/ETagAwareHttpAdapter.java`
- HYPOTHESIS: `cui-http-core/src/main/java/de/cuioss/http/client/adapter/ResilientHttpAdapter.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java`
- HYPOTHESIS: `cui-http-core/src/main/java/de/cuioss/http/client/HttpLogMessages.java`
- HYPOTHESIS: `cui-http-core/src/main/java/de/cuioss/http/client/result/HttpErrorCategory.java`
- OBSERVED: `cui-http-core/src/test/java/de/cuioss/http/client/adapter/`
- HYPOTHESIS: `cui-http-core/src/test/java/de/cuioss/http/client/handler/`
- OBSERVED: `doc/client-handlers-readme.adoc`
- OBSERVED: `doc/http-result-pattern.adoc`
- OBSERVED: `doc/upgrade-notes.adoc` [append]
- OBSERVED: `doc/LogMessages.adoc` [append]

## Dependencies and Sequencing

- Depends on: none
- Overlaps with: PLAN-01 and PLAN-02 on the two appended documents only (`doc/upgrade-notes.adoc`,
  `doc/LogMessages.adoc`); no shared source or test file.
- Adjacent to: the security pipelines and the forwarded package, untouched.

## Hand-Off Command

```text
/land-spec .plan/orchestrator/cui-http-3-4-gateway-contract/plans/PLAN-03-client-deadline-and-log-sanitising.md
```

Append `effort=<level>` to name the effort. The queue row's lane is `runbook`.

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
