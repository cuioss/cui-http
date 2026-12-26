# Landing Analysis: PLAN-05 — Closeout for 3.4: the minor points of the four landings

epic: cui-http-3-4-gateway-contract
workstream: WS-01
pr: #339 (https://github.com/cuioss/cui-http/pull/339), merged through the merge queue as `365bc9215088353f1cd539cb335c05b22516c20d`

> Landing record for one shipped plan. Written by the `analyze` verb on 2026-12-26 from the inbox messages
> `rb-05-closeout-001.md` (landing) and `rb-05-closeout-002.md` (finding), after verifying their claims against
> git, the CI abstraction and the merged code. `M/` stands for `cui-http-core/src/main/java/de/cuioss/http/`,
> `T/` for `cui-http-core/src/test/java/de/cuioss/http/`. Every open point of this record is carried by
> PLAN-06 (`plans/PLAN-06-final-cleanup.md`); nothing is left here alone.

## Deliverable Fidelity vs Spec

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1. Cancellation and deadline edge cases | shipped-as-specified | `M/client/adapter/ExchangeFuture.java:80-88`, twin `M/client/handler/HttpHandler.java:749-758`, `M/client/adapter/HttpAdapter.java:628-637`. The re-entry guard has no deterministic test; it is not observable (see Info). |
| 2. Failure text | shipped, 2(e) partly | (a) to (d) met. (e): `targetForMessage` prints part of a password in one shape (F1), and the parser's exception stays the cause of the builder's `IllegalArgumentException` (F3). |
| 3. Client tests, conventions, documents and notes | shipped-as-specified | No `lombok.NonNull` under the client tests; HTTP-116 and the redirect guard are tested. |
| 4. Header fold and forwarded families | shipped, one place short | `M/security/validation/HeaderNameFold.java:133-158`, `ForwardedResolverConfig.managedHeaderNames()` (`:286`). Three places still give half of the strip recipe (F6). |
| 5. Path pipeline | shipped-as-specified | `M/security/validation/PatternMatchingStage.java:642`, `M/security/pipeline/URLPathValidationPipeline.java:258ff`. |
| 6. Documents and upgrade notes | shipped-as-specified | `doc/http-security/configuration.adoc:257`, `doc/upgrade-notes.adoc`. |

Git confirms 42 files in `365bc92` (2685 insertions, 184 deletions). Five files are outside the declared
surface (`SecurityConfiguration`, `DecodingStage`, `RedirectNotAllowedException`, ADR-0030,
`doc/http-security/README.adoc`); each follows from deliverable 2(a), 5(d) or 5(e).

## Three-Layer Analysis

Read on three layers by one read-only leaf (`execution-context-level-3`). **By reading, no build, no test run,
no write.** The leaf swept 49 test files (39 under `T/client/`, 10 under `T/forwarded/`) for test races.

- **Verdict:** no blocker; three majors (F1, F2, F3); minors F4 to F8.
- **Re-read by the orchestrator:** F1 (traced `https://user:pa/s?s@api.example.org/data` through
  `withoutUserInformation`: the result is `https://user:pa/s`), F3 (`HttpHandler.java:1772`, `:1798`), F6
  (`ForwardedHeaderResolver.java:79-83`), F2 (`T/client/adapter/HttpAdapterCancellationTest.java:385`), F4
  (`@ToString` at `HttpHandler.java:247`). Every other row is the leaf's reading.

### Findings

| # | Severity | Where | What |
|---|----------|-------|------|
| F1 | major | `M/client/handler/HttpHandler.java:1094-1099` | Where the authority ends at a `/`, the `@` test reads only the text in front of the query, so `https://user:pa/s?s@host/data` is named `https://user:pa/s`. Contradicts the Javadoc at `:1041-1048` and `doc/LogMessages.adoc:147`. |
| F2 | major | `T/client/adapter/HttpAdapterCancellationTest.java:385`, `T/client/adapter/HttpAdapterDeadlineContractTest.java:263` | Both read `isCancelled()` on the call before the timer thread has cancelled it. Failed once on `main` (run 51966727331, job `sonar-build`). Repaired by pull request #340, which is open. |
| F3 | major, operator decision | `M/client/handler/HttpHandler.java:1772`, `:1798` | The message is cleaned, the cause is the URI parser's exception, whose message quotes the whole string: `https://user:p^w@host/` prints the password under `Caused by:`. Documented as intended in `doc/upgrade-notes.adoc` (`u34-failure-text`); older than 3.4. |
| F4 | minor | `M/client/handler/HttpHandler.java:247`, `:345` | `@ToString` includes `uri` with user information and query. Older than 3.4. |
| F5 | minor | `M/client/handler/HttpHandler.java:1076` | A target that does not start with its scheme and holds no `//` is named whole. Reachable through a `Location` value over HTTP/2 (leading blank) or with a byte such as U+00A0; what leaks is what the server wrote. |
| F6 | minor | `M/forwarded/ForwardedHeaderResolver.java:79-83`, `doc/forwarded-header-resolution.adoc:225-229`, `M/forwarded/ForwardedHeaderFamily.java:32-34` | Only the first half of the strip recipe. |
| F7 | minor | `M/client/adapter/HttpAdapter.java:624-625`, `:534-546` | "a caller is released only once the exchange has been cancelled" does not hold for a derived stage. Pull request #340 corrects it. |
| F8 | minor | test races C3 to C21 | Listed in full in PLAN-06, deliverable 1. |

Info: zero-width characters pass `sanitizeForMessage` (no credential, look-alike text only).
`https://user:1234/x@host/path` is host, port and path by RFC 3986, no exposure. The guard `pending != this`
cannot be observed, because a re-entrant cancel takes `super.cancel` behind the `isDone()` read. The lost-race
case of `ExchangeFutureTest` covers the adapter class only, not the twin in `HttpHandler`.

### Spec claims

All 21 claims of the spec are corroborated at the base `36b4ac2` (claims 0 to 19 by reading the base sources,
claim 20 by reading; its head test was not run).

## Metrics and Anomalies

- `inbox landing-check`: `complete: false`, `total_tokens` unknown; `surface_delta` unmeasured.
- `review-gate` on #339: 0 unresolved threads; 6 body findings parsed, 0 recorded as handled by the gate. The
  run reports 7 handled (4 + 3), one of them not parsed by the gate. Not re-read comment by comment.
- Merge-group run 51966416649: success. The run of the merge commit on `main` failed once on F2 and was green
  on its second start.
- The landing cites `verify -Ppre-commit` (23795 tests); a full `verify` is not cited, though the spec's
  Done-when asks for it. Not re-run here.
- Code-scanning alerts 98 and 99 to 102 are open (the run calls all five false positives). Not read here.
- `cf19963`, the last commit, has no bot review on record. Sourcery did not review.

## Routing and Merge Behavior

One pull request, merge queue, no force-push. A follow-up pull request #340 (`fix/05-closeout-deadline-test`,
head `4372908`, checks green, waiting for its CodeRabbit review) was opened by the same run after the landing;
the worktree `05-closeout` exists again until it is merged.

## Reconciliation Actions

- Row PLAN-05: `running` to `shipped`, stamped with pr 339, this record and the plan id `05-closeout`.
- 21 claim verdicts stamped `corroborated` at `36b4ac2`.
- Both inbox messages archived; row and spec archived.

## Follow-Ups

PLAN-06 (`final-cleanup`) carries F1, F3 to F6, the test races C3 to C21, and the open residue (code-scanning
alerts, the full `verify`). F2 and F7 are carried by pull request #340; PLAN-06 names it as its precondition
and takes the two repairs over if it is closed without a merge.

## Addendum: pull request 340 (2026-12-26)

Written by `analyze` from the message `rb-05-closeout-003.md`. The follow-up pull request #340 is merged through
the merge queue as `b2cb4c5eeee9086c011de05403841f5347bbf500` (merge-group run 51987121301, success;
`review-gate`: `merge_allowed: true`, 0 threads, 0 body findings). The diff was read in full by the
orchestrator: three files, two assertions changed, no change of behaviour.

- **F2 closed**: both tests wait for the call to end with a `CancellationException`; the first one starts its
  deadline after the server has sent its headers.
- **F7 closed**: the Javadoc of `withDeadline` states the order for a derived stage.
- **Corrected**: the open code-scanning alerts are 98 and 103 (`managedHeaderNames()` and
  `unmanagedHeaderNames()`), not 98 to 102; 99 to 102 never reached `main`. The code was read (both sets are
  unmodifiable); the state of the alerts is the run's statement.
- **Corrected**: the model was `claude-fable-5-2` and, after #340 waited for its review, `claude-opus-5-6`.
- **Corrected**: F6 holds for the two class Javadocs only; `doc/forwarded-header-resolution.adoc:228-229` links
  to the section that has the full recipe.
- Nothing of PLAN-05 is owed: worktree and branch are removed.
