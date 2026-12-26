envelope_version=1
sender_type=plan
sender_id=rb-06-final-cleanup
epic=cui-http-3-4-gateway-contract
kind=landing
created=2026-12-26T21:15:52Z

```landing-facts
schema=landing-facts/1
plan_id=rb-06-final-cleanup
epic=cui-http-3-4-gateway-contract
pr=#342
merge_state=merged
cleanup_owed=false
deliverables_total=4
deliverables_done=4
total_tokens=unknown
harness=claude
model=claude-opus-5-6
effort=not-named
plugin_version=0.1.2339
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=1
review_body_findings_handled=1
sonar_open_new_issues=0
```

# Landing: PLAN-06 final cleanup before 3.4

Pull request #342 (`fix/06-final-cleanup`), merged through the merge queue as `872dcec`. Final head `184f959`. One pull
request, no split. At that head: `verify -Ppre-commit` green with 23833 tests and no rewrite, full `verify` green, checks
green on Java 25 and 27, Sonar 0 open issues and 0 hotspots (analysis revision = head), coverage on new code 98.6 %. The
workflow runs of the merge commit on `main` (Maven Build with the snapshot deploy, CodeQL, Scorecard) are green.

## Deliverables

1. **Test races** - done. C3 to C8, C10 to C17 and C19 to C21 repaired, C9 stated in the test, C18 repaired but for
   `CachingRedirectDispatcher` in `ETagAwareHttpAdapterIntegrationTest`, which states its dependence on sequential
   execution. Test code only. The ETag tests have no `join()` left; the lost race of the `ExchangeFuture` twin in
   `HttpHandler` is covered through `sendAsync`. The pull request has one row for each entry.
2. **The target in a message** - done, (a) to (d). All four "fails at 365bc92" cases were seen red on the unfixed
   `HttpHandler`, which is identical at `365bc92` and `b2cb4c5`.
3. **The strip recipe** - done. Zero-width characters are documented as not replaced.
4. **Residue** - done. (a) Alerts 98 and 103 are open on `main` at `872dcec`; see Residue. (b) Full `verify` green.
   (c) Three runs of the `cui-http-core` suite in a row at `184f959`: no test failed in any of them. Sums of the test
   classes 77.7, 73.2 and 74.5 s against 71.8 s at `b2cb4c5` on the same machine the same evening.

## Hypotheses

- C3 to C21 hold as described: confirmed at the lines the spec names. Beyond the entries: the certificate of C21 had the
  same pattern in `HttpHandlerHostnameVerificationTest` and `HostnameVerificationRelaxingTrustManagerTest`.
- Surefire runs the module one after another in one fork: confirmed, `cui-parent-pom-2.2.0.pom:502-510`,
  `pom.xml:40-44`, no `junit-platform.properties`.
- `Location` with a leading U+00A0 reaches the handler over HTTP/1.1: confirmed by a probe on Java 25 and 27 and a test.
- `Location` with a leading blank reaches the handler over HTTP/2: **refuted** by a probe on both and a test over h2c; the
  JDK client trims it, as over HTTP/1.1. The rule for such a target is kept and covered as a string.
- Alerts 98 and 103 open on `main`: confirmed, `ForwardedResolverConfig.java:286` and `:252`; 99 to 102 are fixed.

## Findings

- Gate-2 review (fresh agent) before the first full build: 12 findings. Fixed: a dead Javadoc link, a complete URI in
  the JDK's `unsupported URI` message from `requestBuilder()` (and so in HTTP-201 and the failure result), an authority
  that already holds an `@`, an assertion that could not fail, a proxy counterpart that did not show what it claimed,
  and smaller ones. One kept as behaviour, see Residue.
- CodeRabbit on `1280742`: one finding in the review body and two threads, all valid and fixed (`22455da`), and a
  follow-up in a thread, valid and fixed (`184f959`). The gate's figure for body findings agrees with this count.
- Sonar at the first head: one `java:S8491`, fixed.

## Decisions taken without asking

- The two copies of the spec differed by more than wording: the ledger copy (re-cut to `b2cb4c5`) drops C1 and C2, which
  pull request 340 did, names alerts 98 and 103, and leaves `doc/forwarded-header-resolution.adoc` as it is. The ledger
  copy was implemented.
- Executor 0.1.2339 against lane 0.1.2344: distance 5, continued.
- Same pattern, beyond the spec's list: `IllegalStateException("Failed to convert URI to URL: ...")` has no cause and
  names what is wrong; `requestBuilder()` throws its own `IllegalArgumentException`; `HttpHandlerBuilder.toString()` prints
  its URIs through `targetForMessage` and leaves out the SSL objects.
- Changed names of targets: `/relative/a@b.example` is now `b.example`; `https://user:pw@host/mail/a@b` is `https://`.
- Mutation checks, never committed: C3, C4, C5, C11, C12, C13, its twin, C15 and C19 fail when what they guard is
  removed. C7 has no such mutation, since a cancelled call is not retryable.
- Commits without a full review of CodeRabbit: `22455da` and `184f959`. It read both in its thread answers.

## Questions asked

None.

## Residue

- **For the operator:** dismiss code-scanning alerts 98 (`managedHeaderNames()`) and 103 (`unmanagedHeaderNames()`),
  `java/internal-representation-exposure`. Both fields are assigned once, in the constructor, as
  `Collections.unmodifiableSet(..)`, so nothing is exposed. The run dismissed nothing.
- The tests of an abandoned retry rely on the JDK releasing delayed tasks in the order of their times, which it does on
  Java 25 and 27 and does not promise. Another order could hide a regression, not fail a correct build. Removing the
  dependence needs a scheduler that can be passed to `ResilientHttpAdapter`, a production change. CodeRabbit accepted the
  scope and does not count that part as addressed.
- What a target cannot tell apart stays and is documented: `https://user:1234/x@host`, `https://token/x@host`, and the
  `user:` of `user:password@host`, which reads as a scheme. An access token used as a user name without `https://` would be
  named that way.
- Sourcery did not review: its free monthly lines are used up until 2027-01-01.
- The runbook: see the report to the user.
