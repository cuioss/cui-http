# PLAN-07: Ping answers UNKNOWN for a host the JDK client refuses, and two small leftovers

epic: cui-http-3-4-gateway-contract
workstream: WS-01

> Staged plan spec — one shippable unit of work, implemented through `/land-spec` (runbook lane).
> This spec is SELF-SUFFICIENT: the emitted command is a one-line pointer and carries no brief.
> See `persona-plan-orchestrator/standards/orchestration-model.md` for the tier and hand-off contract.

## Objective

Close the three points the reading of PLAN-06 (pull request 342, merge commit `872dcec`) left, before 3.4 is
cut: `HttpHandler.pingHead()` and `pingGet()` throw where their Javadoc promises `UNKNOWN`; the adapter tests
wait without a limit through the `*Blocking` methods; one cell of the upgrade notes is incomplete. The epic's
ledger is not read after it is archived, so what this plan does not take up is dropped. Line numbers are those
of `872dcec`. This is a small plan: do not widen it.

## Deliverables

1. **Ping answers `UNKNOWN`.** `HttpHandler.pingWithMethod` (lines 1250-1275) calls `requestBuilder()` inside its
   `try` and catches `RedirectNotAllowedException`, `IOException` and `InterruptedException`. For a URI whose host
   the JDK client does not accept (`http://my_host/`), `requestBuilder()` throws `IllegalArgumentException`, which
   leaves the ping. Catch that exception from the building of the request, log one WARN and return
   `HttpStatusFamily.UNKNOWN`. Catch it around the building alone, not around `send(...)`, so that a programming
   error there still shows. The record is a new one in `HttpLogMessages.WARN` with the free identifier 118:
   HTTP-106 says "IO error" and keeps its meaning. It names the target once, through `targetForMessage`, and
   carries no credential. Add HTTP-118 to `doc/LogMessages.adoc` (table, the identifier range in line 21, and the
   list of records that name a target), the case to the ping passage of `doc/client-handlers-readme.adoc` (about
   line 211), and a sentence to `u34-failure-text` or an entry of its own in `doc/upgrade-notes.adoc`: up to 3.3 a
   ping threw here. `requestBuilder()` itself, `send`, `sendAsync` and the adapters stay as they are.
   - Skills: pm-dev-java:java-core, pm-dev-java:javadoc, pm-dev-java-cui:cui-http, pm-dev-java-cui:cui-logging
   - Persona: implementer
2. **A limit for the blocking test calls.** The `*Blocking` methods wait on `future.get()` without a limit, so a
   regression hangs the build where it should fail. Put a class-level JUnit `@Timeout` (60 seconds, default
   thread mode) on the test classes under `cui-http-core/src/test/java/de/cuioss/http/client/adapter/` that call
   one: `ETagAwareHttpAdapterFailureTextTest`, `ETagAwareHttpAdapterIntegrationTest`, `HttpAdapterTest`,
   `HttpAdapterDeadlineContractTest`, `HttpAdapterDeadlineTest`, `ResilientHttpAdapterIntegrationTest` and
   `ResilientHttpAdapterTest`. The limit is a safety net and decides no outcome; no other change to a test.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-http-testing
   - Persona: module-tester
3. **The upgrade notes.** The table cell at `doc/upgrade-notes.adoc:34-35` says the complete text is on
   `getCause()`, a `Location` or URL string that is no URI excepted. The failure for a URI the JDK client cannot
   send to (`Unsupported URI`) holds no complete text on its cause either; name it there. In the paragraph on a
   target with neither a scheme nor an authority (about lines 405-407) add that nothing is named where its last
   `@` stands in the query or the fragment, as `doc/LogMessages.adoc` says.
   - Skills: pm-documents:ref-asciidoc
   - Persona: documenter

**Done when:**

- A test builds a handler for `http://my_host/` with `allowInsecureHttp(true)` and shows `pingHead()` and
  `pingGet()` returning `UNKNOWN`, with one HTTP-118 record each; it fails at `872dcec` with an
  `IllegalArgumentException` and passes at the head.
- A test with user information and a query in such a URI shows that neither is in the log record.
- `requestBuilder()` still throws `IllegalArgumentException` for that host; its existing test holds unchanged.
- The seven named test classes carry the `@Timeout`; a test class under that folder that calls a `*Blocking`
  method and has none does not exist.
- The two passages of deliverable 3 name the missing cases.
- `verify -Ppre-commit` and the full `verify` are green, and the checks are green on Java 25 and 27.
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to review.
  A failed read is recorded as `unknown`, never as `0`.

## Standing Constraints

- Target version is 3.4; this plan does not cut the release, and 3.4 is not cut before it landed.
- No public signature changes; no new dependency. Build through the executor only.
- Logging through `CuiLogger` and `LogRecord` only; no existing identifier changes its meaning.
- Tests: JUnit 5, CUI generators and MockWebServer, no Mockito, PowerMock or Hamcrest.
- Sonar and code scanning: a finding is fixed in a pushed commit, or dismissed only by the operator. Alerts 98
  and 103 are known, false positives and not part of this plan.

## Claim Labels

- OBSERVED: `pingWithMethod` calls `requestBuilder()` inside its `try` and has no catch for `IllegalArgumentException` — read at `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java` § `pingWithMethod` (lines 1250-1275)
  - verdict: corroborated | checked_at: a5ba25f | by: cui-http-3-4-gateway-contract/handle-open | rescoped: n/a | evidence: read by the orchestrator at a5ba25f, sources equal 872dcec
- OBSERVED: `requestBuilder()` throws `IllegalArgumentException` starting with `Unsupported URI` where the JDK refuses the URI — read at `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java` § `requestBuilder` (lines 530-541)
  - verdict: corroborated | checked_at: a5ba25f | by: cui-http-3-4-gateway-contract/handle-open | rescoped: n/a | evidence: read by the orchestrator at a5ba25f, sources equal 872dcec
- OBSERVED: identifiers 118 and 119 are free; 120 to 127 belong to the forwarded package — read at `cui-http-core/src/main/java/de/cuioss/http/client/HttpLogMessages.java` § `WARN` and `doc/LogMessages.adoc`
  - verdict: corroborated | checked_at: a5ba25f | by: cui-http-3-4-gateway-contract/handle-open | rescoped: n/a | evidence: read by the orchestrator at a5ba25f, sources equal 872dcec
- OBSERVED: a blocking call waits on `future.get()` without a limit — read at `cui-http-core/src/main/java/de/cuioss/http/client/adapter/HttpAdapter.java` § `await` (lines 739-750)
  - verdict: corroborated | checked_at: a5ba25f | by: cui-http-3-4-gateway-contract/handle-open | rescoped: n/a | evidence: read by the orchestrator at a5ba25f, sources equal 872dcec
- HYPOTHESIS: a redirect hop cannot raise the same exception, because `RedirectPolicy.refuse` answers a target without a host with `CROSS_ORIGIN` before the hop is built — confirm/refute at `cui-http-core/src/main/java/de/cuioss/http/client/handler/RedirectPolicy.java` § `refuse` (verify-at-outline)
  - verdict: corroborated | checked_at: b3707dc | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: nextHop asks RedirectPolicy.refuse before rebuildForHop; refuse answers a target without a host with CROSS_ORIGIN; pinned by RedirectPolicyTest.shouldRefuseTargetWithoutAParsedHost

## Expected Surface

- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/client/HttpLogMessages.java`
- OBSERVED: `cui-http-core/src/test/java/de/cuioss/http/client/`
- OBSERVED: `doc/LogMessages.adoc`
- OBSERVED: `doc/client-handlers-readme.adoc`
- OBSERVED: `doc/upgrade-notes.adoc`

## Dependencies and Sequencing

- Depends on: none
- Overlaps with: nothing staged or running.

## Hand-Off Command

```text
/land-spec .plan/orchestrator/cui-http-3-4-gateway-contract/plans/PLAN-07-ping-unknown.md
```

Append `effort=<level>` to name the effort. The queue row's lane is `runbook`.

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
