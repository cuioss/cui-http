envelope_version=1
sender_type=plan
sender_id=rb-07-ping-unknown
epic=cui-http-3-4-gateway-contract
kind=landing
created=2026-12-27T00:17:01Z

```landing-facts
schema=landing-facts/1
plan_id=rb-07-ping-unknown
epic=cui-http-3-4-gateway-contract
pr=#346
merge_state=merged
cleanup_owed=false
deliverables_total=3
deliverables_done=3
total_tokens=unknown
harness=claude
model=claude-fable-5-2
effort=not-named
plugin_version=0.1.2339
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=1
review_body_findings_handled=1
sonar_open_new_issues=0
```

# Landing PLAN-07: ping answers UNKNOWN, and two small leftovers

Pull request #346, merge commit `b3707dc`, merged through the merge queue on 2026-12-27. The three workflow runs
of the merge commit on `main` (Maven Build with the snapshot deploy, CodeQL, Scorecard) are green. The pull
request does not touch `.github/project.yml`, so no Release run started. Worktree removed, branch
`fix/07-ping-unknown` pruned locally and on the remote, main checkout on `main` at `b3707dc`.

## Deliverables

1. **Ping answers `UNKNOWN`** - done. `HttpHandler.pingWithMethod` catches the `IllegalArgumentException` around
   `requestBuilder()` alone, logs the new WARN `HTTP-118` (`HttpLogMessages.WARN.HTTP_PING_UNSUPPORTED_URI`,
   "Cannot ping URI %s: it names no host the HTTP client accepts") with the target through `targetForMessage`, and
   returns `UNKNOWN`. Neither the message of the exception nor the exception is in the record. Documented in
   `doc/LogMessages.adoc` (row, range `HTTP-110–118`, the list of records that name a target, one sentence in the
   failure-text section), in the ping passage of `doc/client-handlers-readme.adoc` and in `u34-failure-text` of
   `doc/upgrade-notes.adoc`. `requestBuilder()`, `send`, `sendAsync` and the adapters are unchanged.
2. **A limit for the blocking test calls** - done. Class-level `@Timeout(60)` on the seven named classes; each
   file changes by one import and the annotation. `grep -l Blocking` over the folder lists these seven and no
   other.
3. **The upgrade notes** - done. The overview cell names `Unsupported URI`; the paragraph on a target with neither
   scheme nor authority says that nothing is named where its last `@` stands in the query or the fragment.

Done when, with the evidence:

- Ping test for `http://my_host/`: `HttpHandlerFailureTextTest.pingOfAHostTheClientRefusesAnswersUnknown`,
  parameterized over `pingHead` and `pingGet`. Run without the fix: both ended with `IllegalArgumentException:
  Unsupported URI http://my_host/: it names no host the HTTP client accepts` from `requestBuilder` called by
  `pingWithMethod`. With the fix: green, one HTTP-118 record each.
- User information and query: `pingOfAHostTheClientRefusesIsLoggedWithoutCredentials`; failed with the same
  exception without the fix.
- `requestBuilder()` and its test `uriTheClientCannotSendToIsReportedWithoutCredentials` are not in the diff.
- `verify -Ppre-commit` and `verify` green at the final head `7616ed7` (23837 tests each, no file rewritten),
  and before it at `c2979b0`. Checks green at `7616ed7`, `build / build (25)` and `build / build (27)` included.
- Sonar read at `7616ed7` (analysis revision equal to the head): `count_status: confirmed`, 0 open issues, 0
  hotspots; quality gate OK, coverage of new code 100.0 %.

## Hypotheses

- A redirect hop cannot raise the same exception: **confirmed**. The JDK refuses a URI without scheme, with a
  scheme other than http/https, or without a host (`HttpRequestBuilderImpl.checkURI`, read in the sources of JDK
  25.0.3). `HttpHandler.nextHop` asks `RedirectPolicy.refuse` (`HttpHandler.java:920` at `872dcec`) before
  `rebuildForHop` (`:929`). `refuse` answers the first two with `UNSUPPORTED_SCHEME` (`RedirectPolicy.java:183`)
  and a target without a host with `CROSS_ORIGIN` (`:191-198`, with `isSameOrigin` at `:257`), also when the name
  is in the allowlist. Confirmed by a run as well: the new
  `RedirectPolicyTest.shouldRefuseTargetWithoutAParsedHost`, green on Java 25 locally and on Java 25 and 27 in CI.

## Findings

- At 3.3, `requestBuilder()` was `HttpRequest.newBuilder().uri(uri)` without a catch, so the exception that left
  a ping up to 3.3 was the one of the JDK client, with the complete URI in its message. The upgrade notes say so.
- The self-review (one fresh agent, code-reviewer persona) found no blocker, major or minor finding and three
  nits; all three were applied in `c2979b0` (the wording of a comment, one sentence under "Who is affected", the
  https pair in the redirect test).

## Decisions taken without asking

- The catch stands around `requestBuilder()` alone, not around `.method(...).build()`: only the first can raise
  the exception the record describes.
- HTTP-118 is logged without the exception: its message names the same target a second time.
- One test beyond the surface of the deliverables, `RedirectPolicyTest.shouldRefuseTargetWithoutAParsedHost`, as
  the run that confirms the hypothesis. It pins existing behaviour and is green at the base.
- The Javadoc of `pingHead()` and `pingGet()` names the four failures that are answered with `UNKNOWN`.
- The readme sentence went into the bullet at line 211 as the spec says. To keep its referent, "the failure"
  behind it became "the `IOException` of the closed client".
- Upgrade notes: a sentence in `u34-failure-text`, not an entry of its own.
- Builds ran routed with `--timeout 1800` instead of in-process in the background: an earlier build of the
  session had been queued, and the build server keeps one heavy build at a time among the many sessions of the
  machine.
- The plain `verify` was run in addition to the gate at both heads, since the "Done when" names both.
- Commit trailer: the attribution lines of the session only; the `plan-marshall` trailer of `resolve` was not
  used.
- Executor skew: executor 0.1.2339 against lane 0.1.2345 at the start (0.1.2346 at the end), last number only,
  within 10: continued.
- `main` moved before the enqueue (`7329496`, #345, parent POM 2.2.0 to 2.2.1, `pom.xml` only). It was merged as
  `7616ed7`, and gates 1 and 3 to 5 were passed again at that head.
- **Commit no reviewer saw:** `7616ed7`, the merge of `main`. CodeRabbit reviewed `c2979b0` on its own when the
  pull request opened and was rate limited at the push of the merge (`review_complete_after_handling`). The merge
  brings only the `pom.xml` change of #345.
- CodeRabbit's one review-body finding (generate the catalogue of `doc/LogMessages.adoc` from the constants,
  rated "poor tradeoff" by itself) was not taken up; answered in the pull request, and CodeRabbit withdrew it.
  The figure of `review-gate` (1 total, 1 handled) equals my own count.

## Questions asked

None.

## Residue

- CodeRabbit asked whether it should open a separate issue for generating the log catalogue. Not answered and not
  opened: that is the owner's decision.
- Sourcery (optional) did not review: the monthly allowance of free lines is used up until 2027-01-01.
- For three reads I used `gh` and not `ci`, all read-only: `gh pr checks 346` for the list of checks at the head,
  and `gh pr list` and `gh api graphql` (merge queue entries) for the release-hold check. The runbook names no
  `ci` verb for the content of the merge queue.
- Nothing is left for a follow-up from the three deliverables.
