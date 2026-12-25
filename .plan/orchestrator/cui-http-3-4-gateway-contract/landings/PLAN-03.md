# Landing Analysis: PLAN-03 — An overall deadline for a client exchange, and sanitised failure text in the client log

epic: cui-http-3-4-gateway-contract
workstream: WS-02
pr: #327 (https://github.com/cuioss/cui-http/pull/327), merged through the merge queue as `e7f80933f5d0ff8299ba2726538687bac5d84263`

> Landing record for one shipped plan. Written by the `analyze` verb on 2026-12-25 from the inbox message
> `rb-03-client-deadline-and-log-sanitising-001.md`, after verifying its claims against git, the CI
> abstraction and the merged code. Paths below are relative to `cui-http-core/src/` unless they start with
> `doc/`; `main/…` stands for `main/java/de/cuioss/http/client/`, `test/…` for `test/java/de/cuioss/http/client/`.

## Deliverable Fidelity vs Spec

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1. Deadline for the whole exchange | shipped-modified | `main/adapter/HttpAdapter.java:518` `withDeadline`, 14 `*Blocking` variants with a `Duration` (681-1032). The deadline sits outside `ResilientHttpAdapter`, so a retrying adapter never sees the timeout failure; only `isRetryable()` holds. No deadline per attempt. |
| 2. What the read timeout covers | shipped-as-specified | `main/adapter/HttpAdapter.java:110-126`, `main/handler/HttpHandler.java:118-137`; states both the Java 25 and the Java 26+ behaviour. |
| 3. Sanitised failure text | shipped-as-specified, plus added-unplanned | `main/adapter/ETagAwareHttpAdapter.java:760-769` (HTTP-114, HTTP-200, result). Added: HTTP-106, 107, 108, 117, 201, and HTTP-115, 116 (build-time warnings, no failed exchange). |
| 4. Tests | shipped-modified | Four new test files; the connection release is asserted on a raw `ServerSocket`, not on MockWebServer. The "no deadline" test is split by `@EnabledForJreRange`. |
| 5. Documentation and upgrade notes | shipped-as-specified | `doc/upgrade-notes.adoc` § 3.4, `doc/client-handlers-readme.adoc`, `doc/http-result-pattern.adoc`, `doc/LogMessages.adoc`. |
| (none) redirect-hop cancellation | added-unplanned | `main/handler/HttpHandler.java:649-711`: `sendAsync` now completes its own future and cancels the hop in flight. Carries both major findings below. |

Git confirms 13 files in `e7f8093`, four of them new tests and no existing test file changed.
`ResilientHttpAdapter.java`, `HttpLogMessages.java` and `HttpErrorCategory.java` are unchanged, as the lane said.

## Three-Layer Analysis

The landing was read on three layers by one read-only leaf, and the orchestrator re-read the points named
under "re-read" before writing them here. The reading is **by reading, no build, no test run, no write**.

- **Dispatch:** one read-only leaf per landing (`execution-context-level-3`) — reason: every full ship is read
  this way; this drain held one landing.
- **Verdict:** layer 1 findings; layer 2 findings; layer 3 findings.
- **Re-read by the orchestrator:** L3-1, L3-2, L3-3, L2-1, L2-2, the layer-1 claims 1, 3, 4, and the two
  conformance deviations on `lombok.NonNull`. Every other row is the leaf's reading and stands as an
  unverified lead.

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence (file:line) |
|---------|-------|---------|----------|----------------------|
| L1-0 | 0: the read timeout bounds the headers only | checked (Java 25) / not_shown_by_reading (Java 26+) | confirms | `main/handler/HttpHandler.java:519`; the lane measured the opposite on Java 26 and 27 |
| L1-1 | 1: `*Blocking` waits with `future.get()` | checked | confirms | `main/adapter/HttpAdapter.java:645`, base line 434 |
| L1-2 | 2: read timeout applied in `requestBuilder` only | checked | confirms | `main/handler/HttpHandler.java:519` |
| L1-3 | 3: HTTP-114/200 written with the raw message | checked | confirms | base `ETagAwareHttpAdapter.java:743-749` |
| L1-4 | 4: `sanitizeForMessage` exists, package-private | checked | confirms | base line 767; now public at `main/handler/HttpHandler.java:864` |
| L1-5 | 5: Token-Sheriff findings name these gaps | not_shown_by_reading by the leaf; read by the orchestrator when the spec was staged | confirms | Token-Sheriff `doc/quality-report/` at `ea244474` |
| L1-6 | 6: a failure message can carry a target with its query | checked | confirms | base `RedirectNotAllowedException.java:97-98` |
| L1-7 | 7: the three places of deliverable 3 are all there are | checked | refutes | `ResilientHttpAdapter` indeed logs none, but HTTP-108, HTTP-201, HTTP-106/107 also wrote exception text (`main/adapter/ETagAwareHttpAdapter.java:708`, 684); the lane fixed them |
| L1-8 | Done-when 2 assumes one JDK behaviour | checked | refutes | CI builds Java 25 and 27 (`.github/project.yml:10`) |
| L1-9 | "additive, existing calls keep behaviour" | checked | refutes | `getBlocking(null)` is now ambiguous (`main/adapter/HttpAdapter.java:706`); listed in `doc/upgrade-notes.adoc:97-108` |

**Layer 1 verdict:** findings — 3 (L1-7, L1-8, L1-9; all handled by the lane)

### Layer 2 — Implemented

| Deliverable | Code trace | Test that can fail | Unexplained file / unborne claim | Verdict |
|-------------|------------|--------------------|---------------------------------|---------|
| 1 | `HttpAdapter.java:518`, 681-1032 | `HttpAdapterDeadlineTest.java:111`, `HttpAdapterDeadlineContractTest.java:104` | L2-3 (minor): a retrying adapter never retries the timeout, the deadline is outside it | checked |
| 2 | `HttpAdapter.java:110`, `HttpHandler.java:118` | `HttpAdapterDeadlineTest.java:160-196` | none | checked |
| 3 | `ETagAwareHttpAdapter.java:760` | `ETagAwareHttpAdapterFailureTextTest.java:118` | L2-2 (minor): the changed HTTP-116 argument (`HttpHandler.java:1531`) has no assertion. HTTP-115 and 116 are explained by no deliverable | checked |
| 4 | `HttpAdapterDeadlineTest.java:143` | — | the huge-deadline test (`ContractTest.java:151`) guards the `ArithmeticException` catch, not the half-range cap | checked |
| 5 | `doc/upgrade-notes.adoc:22` | — | none | checked |
| (added) redirect-hop cancel | `HttpHandler.java:689-711` | **none** | **L2-1 (major):** no added test issues a redirect and cancels; existing tests are unchanged and cannot guard it | checked |

**Layer 2 verdict:** findings — 3 (one major, two minor)

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 | `main/handler/HttpHandler.java:650` | `handler.sendAsync(..).thenApply(f).cancel(true)`, `adapter.get().thenApply(f).cancel(true)`, `withDeadline` on a mapped future | `sendAsync` returns a plain `CompletableFuture`; a cancellation of a derived stage no longer reaches the request (base line 603 returned the JDK-derived chain). The request runs on; up to Java 25 a stalled body holds it. `ETagAwareHttpAdapter.java:773` covers the directly returned future only. Not in the upgrade notes (`doc/upgrade-notes.adoc:47` says existing calls keep their behaviour). That the JDK future passes a cancellation of a derived stage on is taken from the code's own comment in `sendAsyncHop` and from the leaf's reading of the JDK 25 source, not re-measured. | major |
| L3-2 | `main/adapter/HttpAdapter.java:548` | the exchange completes at the moment the deadline fires | the timer branch completes `bounded` with the timeout failure without reading the result of `exchange.cancel(true)`; a finished outcome can be replaced by a timeout, depending on scheduling | minor |
| L3-3 | `main/adapter/ETagAwareHttpAdapter.java:760` | refused redirect whose source plus target exceed about 146 characters | the whole `CompletionException` text is cut at 256, so HTTP-200 and the result lose the reason and part of the target | minor |
| L3-4 | `main/adapter/ETagAwareHttpAdapter.java:684` | a caller header value with CR or LF (e.g. a bearer token) | the JDK's "invalid header value" text carries the value into HTTP-201 and the result; pre-existing on a touched line | minor |
| L3-5 | `main/handler/HttpHandler.java:656` | `orTimeout`, `completeOnTimeout`, `complete` on the returned future | every completion now ends the request, not only a cancellation; the upgrade notes speak of cancellation only | info |
| L3-6 | `main/handler/HttpHandler.java:1576`, 1415, 1432, 1479, 832 | — | DEBUG and build exception messages still carry the full URI with user information and query; pre-existing | info |
| L3-7 | `main/handler/HttpHandler.java:279`, 867 | U+2028, U+2029, bidi controls; a supplementary character at index 255 | pass the sanitiser; `substring` can split a surrogate pair | info |
| L3-8 | `main/adapter/ETagAwareHttpAdapter.java:1124`, 673 | a remote-chosen ETag | written unsanitised at DEBUG; pre-existing | info |
| L3-9 | `main/adapter/HttpAdapter.java:672`; `main/HttpLogMessages.java:62`; `test/handler/HttpHandlerRedirectTest.java:370` | — | Javadoc link text does not match the heading; stale comments | info |

**Layer 3 not shown by reading:** whether any other exception text reaching `ETagAwareHttpAdapter.java:760`
carries a target with a query; the Java 26+ behaviour of the request timeout; that the tests fail at `37b5626`.

**Layer 3 verdict:** findings — 9 (one major, three minor, five info)

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| CLAUDE.md | CuiLogger only, private static final | conforms | `HttpHandler.java:249`, `ETagAwareHttpAdapter.java:223` |
| CLAUDE.md / spec | LogRecord with stable identifiers | conforms | `HttpLogMessages.java` unchanged |
| agents.md:61 | `assertLogMessagePresentContaining` for log validation | deviates | tests use `resolveLogMessagesContaining` (`ETagAwareHttpAdapterFailureTextTest.java:239`) |
| CLAUDE.md | JUnit 5 only | conforms | imports of the four new test files |
| CLAUDE.md | JSpecify `@Nullable`/`@NonNull` | deviates (tests only) | `lombok.NonNull` at `HttpAdapterDeadlineTest.java:28`, `ETagAwareHttpAdapterFailureTextTest.java:34`, `HttpHandlerFailureTextTest.java:26` |
| CLAUDE.md | public API Javadoc with examples | conforms | `HttpAdapter.java:133-140`, 490-498 |
| ADR-0008 | additive API | conforms | new overloads, `sanitizeForMessage` widened; see L1-9 |
| spec | no new dependency | conforms | no `pom.xml` in the diff |
| spec | no sleep over five seconds | conforms | `HttpAdapterDeadlineTest.java:253`, 284 |
| agents.md:125 | AsciiDoc cross-references use `xref:` | deviates | `doc/LogMessages.adoc:35-102`, `doc/client-handlers-readme.adoc:35` |
| CLAUDE.md | gate, verify, coverage, Sonar | not_shown_by_reading | lane: 20870 tests at `81c42e7`, Sonar 0 |

## Minors kept here (no deliverable)

| Finding | Severity | File:line |
|---------|----------|-----------|
| L3-2 timer branch can replace a finished outcome | minor | `main/adapter/HttpAdapter.java:548` |
| L3-3 256-character cut loses the refusal reason | minor | `main/adapter/ETagAwareHttpAdapter.java:760` |
| L3-4 header value in HTTP-201 | minor | `main/adapter/ETagAwareHttpAdapter.java:684` |
| L2-2 HTTP-116 argument without an assertion | minor | `main/handler/HttpHandler.java:1531` |
| L2-3 deadline outside the retrying adapter | minor | `main/adapter/HttpAdapter.java:518` |
| L3-6 to L3-9, the three conformance deviations | info | as listed above |
| Lane residue: streaming body handler ends the exchange at the headers; two untested branches of `HttpHandler`; cause logged as a throwable in the examples of `doc/http-result-pattern.adoc` | info | message `rb-03-…-001.md` § Residue |

L3-5 is taken up by PLAN-04 deliverable 3, because it is the same paragraph of the upgrade notes.

## Metrics and Anomalies

- Tokens: `unknown` — the harness measured none; recorded as unobserved, not as zero. This makes the
  landing-check report `complete: false` (`missing_keys: total_tokens`).
- Duration: not carried by the message. Merge at 2026-12-25T17:22:52Z, landing message 17:27:27Z.
- Anomalies: executor skew 0.1.2316 / lane 0.1.2317 (tolerated); the first quality gate timed out at 300 s on
  a loaded machine; builds waited up to 26 minutes for the one build-server slot; the spec path of the
  hand-off did not exist in the main checkout because the ledger had not been landed (the lane resolved it in
  the ledger worktree).

## Routing and Merge Behavior

- Review: CodeRabbit reviewed `6f59afc` (2 threads, both resolved); `41a1db0` and the merge commit `81c42e7`
  were seen by no reviewer; Sourcery did not review (allowance used up). Re-read at 2026-12-25T17:33:08Z with
  `runbook_lane review-gate --pr-number 327`: `unresolved_review_threads` 0 (landing 0, agrees);
  `review_body_findings_total` 0 against the landing's 8. The landing itself says the gate reported 0 and the
  8 are its own count of the review body; under the owner rule the difference is `undecidable`, and it is the
  lane's misstatement of a machine-read key, stated here once. `review_body_findings_handled` 8: the progress
  file line 49 lists the eight and line 50 says all handled; no `finding:` lines exist, so the number is
  **not re-verified**.
- CI/merge: all checks green on Java 25 and 27; merged through the merge queue (merge-group run 51821019297,
  success). `origin/main` moved once during the run; no conflict. No collision with PLAN-01.
- Halt-answer provenance: none; the lane asked no question.
- Sonar: landing `sonar_open_new_issues=0`; not re-read by this analysis after the merge.

## Reconciliation Actions

- [x] row `status` → `shipped` — `orchestrator queue --transition PLAN-03 --status shipped`
- [x] row `pr` stamped — `327`
- [x] row `landing` stamped — `landings/PLAN-03.md`
- [x] row `plan_marshall_plan_id` stamped — `03-client-deadline-and-log-sanitising` (from the sender)
- [x] claim verdicts persisted on the spec (claims 0-7) — `corpus set-verdict`, producer `cui-http-3-4-gateway-contract/analyze`
- [x] epic.md narrative reconciled; Open Defect for the incomplete landing (`total_tokens`)
- [x] PLAN-04 staged in WS-02 on the operator's word
- [x] resume anchor updated; `queue-view.md` regenerated and committed with the row change

## Follow-Ups

Routing under the `consolidating` profile (`standards/plan-profiles/consolidating.md`): a major and a test
that cannot fail become deliverables; minors and infos stay in this record. No open staged plan fits (PLAN-02
is the header and forwarded surface of WS-01), so a new plan was staged, on the operator's answer
"Stage PLAN-04" of 2026-12-25.

- L3-1 (derived-stage cancellation) → PLAN-04 deliverable 1.
- L2-1 (no test for the redirect-hop cancel) → PLAN-04 deliverable 2.
- L3-5 (every completion ends the request) → PLAN-04 deliverable 3.
- 3.4 is not cut before PLAN-04 landed.
