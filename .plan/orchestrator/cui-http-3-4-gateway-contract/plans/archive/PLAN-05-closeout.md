# PLAN-05: Closeout for 3.4: the minor points of the four landings

epic: cui-http-3-4-gateway-contract
workstream: WS-01

> Staged plan spec — one shippable unit of work, implemented through `/land-spec` (runbook lane).
> This spec is SELF-SUFFICIENT: the emitted command is a one-line pointer and carries no brief.
> See `persona-plan-orchestrator/standards/orchestration-model.md` for the tier and hand-off contract.

## Objective

Close, before 3.4 is cut, the minor points the readings of the four merged plans left: PLAN-03 (pull request
327) and PLAN-04 (pull request 333) in `de.cuioss.http.client`, PLAN-01 (pull request 326) and PLAN-02 (pull
request 336) in the security and forwarded packages and their documents. None is a blocker. Each is a place
where the code does something other than its own Javadoc or the 3.4 upgrade notes say, where a remote-chosen
text reaches a log line or a result unsanitised, or where a document lacks what the code does. One is the
smuggling case the epic set out to close, left open in the documented recipe: a gateway that strips what
`unmanagedHeaderNames()` returns still forwards the underscore spelling of a header its proxy manages. The
epic's ledger is not read after it is archived, so what this plan does not take up is dropped.

Deliverables 1 to 3 are the client packages, 4 to 6 the security and forwarded packages; the two halves share
no source or test file and can be worked in either order.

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
4. **Header fold and forwarded families.** (a) `HeaderNameFold.isOtherSpellingOfAny` throws
   `NullPointerException` for a `null` managed name wherever it stands in the collection, as its Javadoc
   says. (b) The Javadoc of `ForwardedResolverConfig` and `doc/forwarded-header-resolution.adoc` tell a
   gateway the second half of the recipe: besides removing the unmanaged names, remove every incoming header
   that is another spelling of a managed forwarded name (`X_Forwarded_For` beside a managed
   `X-Forwarded-For`), with `isOtherSpellingOfAny` over the managed names; offer the managed names for that
   from the configuration if no accessor returns them yet. (c) State in the builder Javadoc what a
   `deFactoPrecedence` for a family declared unmanaged means, in both directions, or reject the combination;
   whichever is chosen is tested.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:javadoc
   - Persona: security-expert
5. **Path pipeline: statements and one comparison.** (a) The Javadoc of `validateWirePath` names both cases
   in which it rejects what `validate` accepts (a raw character, and a length the NFKC expansion exceeds), and
   says that NFKC folding rewrites the forwarded path (`/%EF%BD%81dmin` yields `/admin`). (b) The Javadoc of
   `allowPathParameters` names the stages that read it. (c) `CanonicalPath.decoded` says what holds for a
   scheme-bearing input. (d) The sentence "every earlier detection keeps its own type" names its exception
   for a `..;` segment. (e) Under a configuration that admits path parameters, a blocked path segment is also
   found when it carries a parameter (`/config/etc;x/settings` with `etc` blocked). (f)
   `CanonicalPathTestCase` in the `generators` classifier gets a usage example.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:javadoc
   - Persona: security-expert
6. **Documents and upgrade notes.** `doc/http-security/configuration.adoc` describes the two-form result of
   the path pipeline and the validation of an already decoded input. The 3.4 upgrade notes name: the
   allow-list written with the underscore spelling among the affected; that a directly constructed
   `HEADER_VALUE` pattern stage now rejects under the flag and the header-value pipeline has three stages;
   that a free-text header value starting with `javascript:` is refused under `strict()` and `paranoid()`;
   and the two combinations no preset has under which the script-scheme check passes a value (a non-ASCII
   blank in front under `allowExtendedAscii`, another letter case under `caseSensitiveComparison`).
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter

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
- `isOtherSpellingOfAny(Arrays.asList("X-User-Id", null), "x-user-id")` throws `NullPointerException`; the
  test fails at `36b4ac2` and passes at the head.
- A test builds a configuration with `managedFamilies({X_FORWARDED})`, applies the documented recipe to a
  request carrying `X_Forwarded_For` and `Forwarded`, and shows both removed and `X-Forwarded-For` kept; the
  recipe in `doc/forwarded-header-resolution.adoc` is the one the test runs.
- Under `lenient()` with `etc` in `blockedPathPatterns`, `/config/etc;x/settings` is rejected and
  `/config/etcetera;x/settings` is accepted; the first fails at `36b4ac2` and passes at the head.
- A test shows `validateWirePath` rejecting with `PATH_TOO_LONG` an input `validate` accepts under
  `strict()`, the case the Javadoc now names; if no such input exists, the Javadoc is left as it is and the
  pull request says so.
- Every existing test under `cui-http-core/src/test/java/de/cuioss/http/forwarded/` and
  `cui-http-core/src/test/java/de/cuioss/http/security/` holds; a changed assertion is named in the pull
  request with its reason.
- The quality gate and the full verify (`verify`, not only `verify -Ppre-commit`) are green, and the tree
  carries no unattributed gate churn.
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to review.
  A failed read is recorded as `unknown`, never as `0`.

## Standing Constraints

- Target version is 3.4; this plan does not cut the release, and 3.4 is not cut before it landed.
- The published API grows additively (ADR-0008); no new public type in the client packages. No new
  dependency. Build through the executor only.
- Logging through `CuiLogger` and `LogRecord` only; no log identifier changes its meaning.
- The forwarded resolver keeps its fail-closed rules (ADR-0002, ADR-0021, ADR-0027); nothing here changes a
  resolution result.
- `..;` stays rejected under every configuration (ADR-0028); a pattern literal enforced by a named preset is
  decidable from the HTTP component alone (ADR-0015).
- Tests: JUnit 5, CUI generators and MockWebServer, no Mockito, PowerMock or Hamcrest; every new rejection
  has a legitimate counterpart that is accepted. A test that waits uses short limits and never sleeps longer
  than five seconds. Java 25 and Java 27 both build in CI; a test whose outcome differs between them is split
  by `@EnabledForJreRange`.
- Sonar: an open finding is fixed in a pushed commit, or dismissed only on the operator's selection.

## Claim Labels

- OBSERVED: `cancel` of the package-private exchange future calls `super.cancel` and then cancels the call in flight whenever `super.cancel` returned true, which it also does for a stage that is cancelled already — read at `cui-http-core/src/main/java/de/cuioss/http/client/adapter/ExchangeFuture.java` § `cancel` (lines 70-75)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read at base 36b4ac2 by the analyze leaf, landing record landings/PLAN-05.md
- OBSERVED: the private twin in the handler does the same — read at `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java` § `ExchangeFuture.cancel` (lines 714-741)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read at base 36b4ac2 by the analyze leaf, landing record landings/PLAN-05.md
- OBSERVED: `withDeadline` calls `exchange.cancel(true)` from the completion of the bounded future — read at `cui-http-core/src/main/java/de/cuioss/http/client/adapter/HttpAdapter.java` § `withDeadline` (lines 594-603)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read at base 36b4ac2 by the analyze leaf, landing record landings/PLAN-05.md
- OBSERVED: the adapter decides by `exchange.isCancelled()` whether a failed call is logged — read at `cui-http-core/src/main/java/de/cuioss/http/client/adapter/ETagAwareHttpAdapter.java` § `executeAsyncRequest` (line 765)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read at base 36b4ac2 by the analyze leaf, landing record landings/PLAN-05.md
- OBSERVED: the teardown is registered by `whenComplete` on the returned future before the caller can chain — read at `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java` § `sendAsync` (line 692)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read at base 36b4ac2 by the analyze leaf, landing record landings/PLAN-05.md
- OBSERVED: `sanitizeForMessage` cuts with `substring` at a fixed length — read at `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java` § `sanitizeForMessage` (lines 955-958)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read at base 36b4ac2 by the analyze leaf, landing record landings/PLAN-05.md
- OBSERVED: nine client test files import `lombok.NonNull` — read at `cui-http-core/src/test/java/de/cuioss/http/client/adapter/HttpAdapterDeadlineTest.java` (line 28) and its siblings
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read at base 36b4ac2 by the analyze leaf, landing record landings/PLAN-05.md
- HYPOTHESIS: the timer branch of `withDeadline` completes the bounded future with the timeout failure without reading whether the exchange had finished — confirm/refute at `cui-http-core/src/main/java/de/cuioss/http/client/adapter/HttpAdapter.java` § `withDeadline` (verify-at-outline)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read at base 36b4ac2 by the analyze leaf, landing record landings/PLAN-05.md
- HYPOTHESIS: the adapter sanitises the whole text of a `CompletionException`, so a long refused redirect loses its reason at the cut; the JDK's text for an invalid header value carries the value into HTTP-201; a response ETag is written unsanitised at DEBUG — confirm/refute at `cui-http-core/src/main/java/de/cuioss/http/client/adapter/ETagAwareHttpAdapter.java` § `executeAsyncRequest` and the cache methods (verify-at-outline)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read at base 36b4ac2 by the analyze leaf, landing record landings/PLAN-05.md
- HYPOTHESIS: DEBUG lines and exception messages in the handler carry the full URI with user information and query — confirm/refute at `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java` § the `LOGGER.debug` calls and the request-building methods (verify-at-outline)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read at base 36b4ac2 by the analyze leaf, landing record landings/PLAN-05.md
- HYPOTHESIS: HTTP-116 has no test that asserts its argument, and the guard that stops a cancelled exchange from following a redirect has no test of its own — confirm/refute at `cui-http-core/src/test/java/de/cuioss/http/client/handler/` (verify-at-outline)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read at base 36b4ac2 by the analyze leaf, landing record landings/PLAN-05.md
- OBSERVED: `isOtherSpellingOfAny` returns `false` on a case-only match inside the loop, before a later `null` element is reached — read at `cui-http-core/src/main/java/de/cuioss/http/security/validation/HeaderNameFold.java` § `isOtherSpellingOfAny` (lines 135-141)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read at base 36b4ac2 by the analyze leaf, landing record landings/PLAN-05.md
- OBSERVED: the managed-families Javadoc tells the caller to remove the unmanaged names in folded form and says nothing about another spelling of a managed name — read at `cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedResolverConfig.java` § class Javadoc "Managed families" (lines 48-64)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read at base 36b4ac2 by the analyze leaf, landing record landings/PLAN-05.md
- OBSERVED: the forwarded document gives the same recipe — read at `doc/forwarded-header-resolution.adoc` § the section on `unmanagedHeaderNames()` (lines 436-441)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read at base 36b4ac2 by the analyze leaf, landing record landings/PLAN-05.md
- OBSERVED: the Javadoc of `allowPathParameters` says it is consulted by `DecodingStage` — read at `cui-http-core/src/main/java/de/cuioss/http/security/config/SecurityConfigurationBuilder.java` § `allowPathParameters` (line 425)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read at base 36b4ac2 by the analyze leaf, landing record landings/PLAN-05.md
- OBSERVED: the Javadoc of `validateWirePath` names one case in which it rejects what `validate` accepts — read at `cui-http-core/src/main/java/de/cuioss/http/security/pipeline/URLPathValidationPipeline.java` § `validateWirePath` (line 253)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read at base 36b4ac2 by the analyze leaf, landing record landings/PLAN-05.md
- OBSERVED: `CanonicalPath.decoded` is documented as dot-segment-normalised without a restriction — read at `cui-http-core/src/main/java/de/cuioss/http/security/data/CanonicalPath.java` § record Javadoc (line 55)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read at base 36b4ac2 by the analyze leaf, landing record landings/PLAN-05.md
- OBSERVED: the configuration page mentions `validateWirePath` once and does not describe the two-form result — read at `doc/http-security/configuration.adoc` (line 116)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read at base 36b4ac2 by the analyze leaf, landing record landings/PLAN-05.md
- HYPOTHESIS: the configuration offers no accessor for the header names of the managed families — confirm/refute at `cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedResolverConfig.java` § `managedFamilies()` and `cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderFamily.java` § `headerNames()` (verify-at-outline)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read at base 36b4ac2 by the analyze leaf, landing record landings/PLAN-05.md
- HYPOTHESIS: the block-list of path patterns compares whole segments, so `etc;x` does not match a blocked `etc` — confirm/refute at `cui-http-core/src/main/java/de/cuioss/http/security/validation/PatternMatchingStage.java` § the blocked-path-pattern check (verify-at-outline)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read at base 36b4ac2 by the analyze leaf, landing record landings/PLAN-05.md
- HYPOTHESIS: under `strict()` an input whose NFKC expansion exceeds the path limit is accepted by `validate` and rejected by `validateWirePath` — confirm/refute with a test at `cui-http-core/src/test/java/de/cuioss/http/security/pipeline/URLPathCanonicalPathTest.java` (verify-at-outline)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: read at base 36b4ac2 by the analyze leaf, landing record landings/PLAN-05.md

## Expected Surface

- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/client/handler/HttpHandler.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/client/adapter/ExchangeFuture.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/client/adapter/HttpAdapter.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/client/adapter/ETagAwareHttpAdapter.java`
- HYPOTHESIS: `cui-http-core/src/main/java/de/cuioss/http/client/adapter/ResilientHttpAdapter.java`
- OBSERVED: `cui-http-core/src/test/java/de/cuioss/http/client/`
- OBSERVED: `doc/LogMessages.adoc`
- OBSERVED: `doc/client-handlers-readme.adoc`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/security/validation/HeaderNameFold.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedResolverConfig.java`
- HYPOTHESIS: `cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderFamily.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/security/pipeline/URLPathValidationPipeline.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/security/config/SecurityConfigurationBuilder.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/security/data/CanonicalPath.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/security/validation/PatternMatchingStage.java`
- HYPOTHESIS: `cui-http-core/src/main/java/de/cuioss/http/security/validation/PathParameterPolicyStage.java`
- OBSERVED: `cui-http-core/src/test/java/de/cuioss/http/security/`
- OBSERVED: `cui-http-core/src/test/java/de/cuioss/http/forwarded/`
- OBSERVED: `doc/forwarded-header-resolution.adoc`
- OBSERVED: `doc/http-security/configuration.adoc`
- OBSERVED: `doc/security-readme.adoc`
- OBSERVED: `doc/upgrade-notes.adoc` [append]

## Dependencies and Sequencing

- Depends on: none
- Overlaps with: nothing staged or running.
- Adjacent to: the cookie pipeline, the converter package and the benchmarking module, untouched.

## Six deliverables in one plan

The scope-bloat guard would split a plan of this size. The operator decided on 2026-12-26 to keep the
closeout as one plan; the rationale is that every item is small and the plan is the last before the release.

## Hand-Off Command

```text
/land-spec .plan/orchestrator/cui-http-3-4-gateway-contract/plans/PLAN-05-closeout.md
```

Append `effort=<level>` to name the effort. The queue row's lane is `runbook`.

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
