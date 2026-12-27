# Landing Analysis: PLAN-02 — Header-name folding, header-value patterns and forwarded-family handling

epic: cui-http-3-4-gateway-contract
workstream: WS-01
pr: #336 (https://github.com/cuioss/cui-http/pull/336), merged through the merge queue as `36b4ac279cbda9e31347df053310e3fb6e512146`

> Landing record for one shipped plan. Written by the `analyze` verb on 2026-12-26 from the inbox message
> `rb-02-header-and-forwarded-hardening-001.md`, after verifying its claims against git, the CI abstraction and
> the merged code. `M/` stands for `cui-http-core/src/main/java/de/cuioss/http/`, `T/` for
> `cui-http-core/src/test/java/de/cuioss/http/`.

## Deliverable Fidelity vs Spec

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1. Header-name folding | shipped-as-specified | `M/security/validation/HeaderNameFold.java` (`fold`, `sameFolded`, `isOtherSpellingOfAny`), `M/security/validation/AllowBlockListStage.java:216-217` folds entries and incoming names on both lists. |
| 2. Header-value pattern stage | shipped-as-specified | `M/security/pipeline/HTTPHeaderValidationPipeline.java`, `M/security/validation/PatternMatchingStage.java:349`, 532-576, `SecurityDefaults.HEADER_VALUE_SCRIPT_SCHEMES` (`javascript:`, `vbscript:`), gated by `failOnSuspiciousPatterns`. |
| 3. Forwarded family: names to strip | shipped-modified | The configuration had no notion of a family (spec hypothesis refuted), so the run added the declaration `managedFamilies` (`M/forwarded/ForwardedResolverConfig.java:305`, default all three) and `unmanagedHeaderNames()`; `ForwardedHeaderFamily` is new. The set is empty unless the caller declares. |
| 4. Attack and legitimate corpus | shipped-as-specified | Two generators, four databases (16, 13, 17, 11 entries), `ValidHTTPHeaderValueGenerator` extended. |
| 5. Documentation and upgrade notes | shipped-as-specified | `doc/upgrade-notes.adoc` (two entries), `doc/security-readme.adoc`, `doc/forwarded-header-resolution.adoc:403-474`. |

Git confirms 54 files in `36b4ac2` (3846 insertions, 120 deletions). Added beyond the deliverables:
`M/forwarded/ForwardedValueSanitizer.java` (package-private), which keeps the new script-scheme check out of
the forwarded resolver. `doc/LogMessages.adoc` is on the expected surface and unchanged: no log message was added.

## Three-Layer Analysis

Read on three layers by one read-only leaf; the orchestrator re-read the points named below before writing
them. **By reading, no build, no test run, no write.**

- **Dispatch:** one read-only leaf per landing (`execution-context-level-3`) — reason: every full ship is read
  this way; this drain held one landing.
- **Verdict:** layer 1 findings; layer 2 no findings; layer 3 findings. No blocker, no major.
- **Re-read by the orchestrator:** L3-2, the fold in `AllowBlockListStage.canonicalise`, the managed-families
  Javadoc and default, the equivalence of `ForwardedValueSanitizer` with the factory pipeline at `36b4ac2^`,
  the upgrade-notes entry on the fold, and claim 2 in the API Sheriff findings file. Every other row is the
  leaf's reading and stands as an unverified lead.

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence (file:line) |
|---------|-------|---------|----------|----------------------|
| L1-c0 | 0: the header pipeline is length plus character only | checked | confirms | `M/security/pipeline/HTTPHeaderValidationPipeline.java:144-145` at `36b4ac2^`; names also pass `AllowBlockListStage` (`:149`) |
| L1-c1 | 1: the resolver Javadoc presumes the ingress strips | checked | confirms | `M/forwarded/ForwardedHeaderResolver.java:96` at `36b4ac2^`, said about the precedence tie-breaker |
| L1-c2 | 2: API Sheriff findings QR-035, QR-194, QR-073, QR-130 | checked | confirms | API Sheriff `findings.adoc:788`, 1657, 1515, 1593 |
| L1-c3 | 3: one place decides the allow/block match | checked | confirms | `M/security/validation/AllowBlockListStage.java:171`, 193, 232, 304 at `36b4ac2^` |
| L1-c4 | 4: managed names derivable from the configuration | checked | refutes | `M/forwarded/ForwardedResolverConfig.java:108-113` at `36b4ac2^` has no family field; the resolver reads all three families |
| L1-c5 | 5: no fold helper exists | checked | confirms | no fold in main at `36b4ac2^` |
| L1-1 | deliverable 3 and Done-when 4 presume "a resolver configured for one family" | checked | refutes | the concept did not exist; hedged as verify-at-outline, the run added the declaration; minor |
| L1-2 | deliverable 1 folds the allow-list too | checked | refutes | with `allowedHeaderNames={X-User-Id}`, `X_User_Id` was rejected in 3.3 and is admitted now (`AllowBlockListStage.java:216-217`); spec-mandated and stated in `doc/upgrade-notes.adoc:111`; minor |
| L1-3 | only `_` and `-` fold | checked | confirms | `X.User.Id` stays a different name; the lane names it as residue; info |

**Layer 1 verdict:** findings — 2 minor (in the spec), 1 info

### Layer 2 — Implemented

| Deliverable | Code trace | Test that can fail | Unexplained file / unborne claim | Verdict |
|-------------|------------|--------------------|---------------------------------|---------|
| 1 | `HeaderNameFold.java`, `AllowBlockListStage.java:177`, 216-217 | `T/security/pipeline/HeaderAndContentTypeEnforcementRegressionTest` `refusesEverySpellingOfABlockedName`, `acceptsAnotherName` | none | checked |
| 2 | `PatternMatchingStage.java:349`, 532-576 | same class `strictRefusesAScriptScheme`; `HeaderValuePatternStageTest` | none | checked |
| 3 | `ForwardedHeaderFamily.java`, `ForwardedResolverConfig.java:153-158`, 230, 431 | `T/forwarded/ForwardedManagedFamiliesTest` `xForwardedOnly`, `rfc7239Only` | none | checked |
| 4 | generators and databases | `HeaderNameSmugglingAttackDatabaseTest`, `HeaderValuePatternAttackDatabaseTest`; the legitimate databases are false-positive guards | none | checked |
| 5 | the three documents | — | none | checked |

Done-when: bullets 1-4 are borne by the tests named. Bullet 3 is tested with 200 random draws
(`everyPresetAcceptsGeneratedValues`), not literally every value. Bullet 5: the existing forwarded tests are
unchanged (two files added); that they pass, and bullets 6 and 7 (gate, full verify, Sonar), are
`not_shown_by_reading`. The landing cites `verify -Ppre-commit` only, not the full verify.

**Layer 2 verdict:** no findings — no test that cannot fail, no false Done-when, no unexplained file

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 | `M/forwarded/ForwardedResolverConfig.java:50-64`; `doc/forwarded-header-resolution.adoc:403-474` | `managedFamilies({X_FORWARDED})`, a proxy that overwrites `X-Forwarded-For` by exact name, client sends `X_Forwarded_For: 6.6.6.6` | the strip recipe covers the underscore spellings of the unmanaged families only; the underscore spelling of a managed name survives and a folding upstream reads it. The resolver's own result is unaffected; `isOtherSpellingOfAny` could detect it, the documents do not say so | minor |
| L3-2 | `M/security/validation/HeaderNameFold.java:135-141` | `isOtherSpellingOfAny(Arrays.asList("X-User-Id", null), "x-user-id")` | returns `false` at the early return before the `null` is reached, although the Javadoc promises `NullPointerException` for any `null` managed name; order-dependent | minor |
| L3-3 | `doc/upgrade-notes.adoc:122-129` | an allow-list entry `X_Foo` | now admits `X-Foo`; the notes say it only in general terms | info |
| L3-4 | `AllowBlockListStage.java:216-217` | a standalone block-list and a non-ASCII case variant (Kelvin sign) | no longer matches; stated in the notes, unreachable in the pipeline | info |
| L3-5 | `PatternMatchingStage.java:349` | a directly constructed `HEADER_VALUE` stage | was a pass-through, now throws under the flag; the notes speak of the pipeline only | info |
| L3-6 | `PatternMatchingStage.java:539`, 569 | `allowExtendedAscii` with the flag and U+00A0 before `javascript:`; `caseSensitiveComparison=true` and `JavaScript:` | both pass; no preset combines either; the lane names the first | info |
| L3-7 | `PatternMatchingStage.java:532-552` | a free-text value `JavaScript: The Good Parts` | refused under `strict()` and `paranoid()`; inherent in the spec's choice | info |
| L3-8 | `ForwardedResolverConfig.java:304-305` | `managedFamilies({X_PROXY})` with the default `deFactoPrecedence(X_FORWARDED)` | accepted without a cross-check; the lane names the reverse combination | info |

Confirmed by the reading: the fold applies to entries and values on both lists and leaves content types
alone; the script-scheme check returns before any work when the flag is off (ADR-0006 holds) and handles a
leading blank, tab and mixed case; the ten names the resolver reads are all in `ForwardedHeaderFamily`,
folded and unmodifiable; `managedFamilies` is never read by the resolver; `ForwardedValueSanitizer` builds
exactly the length and the character stage the factory pipeline built at `36b4ac2^`; no public signature
was removed or changed.

**Layer 3 not shown by reading:** build, test and coverage results (23643 tests, new-code coverage 100 %),
the fails-before runs, Sonar at the head.

**Layer 3 verdict:** findings — 2 minor, 6 info

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| CLAUDE.md | CuiLogger only; JUnit 5 only; JSpecify; Javadoc on public API | conforms | no logging added; no Mockito or Hamcrest in the new tests; Javadoc on the new types |
| ADR-0008 / spec | additive; behaviour changes in the upgrade notes; no new dependency | conforms | no `pom.xml` in the diff; `doc/upgrade-notes.adoc:105-129` |
| ADR-0002, 0021, 0027 / spec | no resolution result changes | conforms | `ForwardedValueSanitizer.java:41-47` against `PipelineFactory.java:238-241` at `36b4ac2^` |
| spec | gate, full verify, Sonar, coverage | not_shown_by_reading | lane: `verify -Ppre-commit` green, Sonar 0 issues and 0 hotspots |

## Minors kept here (no deliverable)

| Finding | Severity | File:line |
|---------|----------|-----------|
| L3-1 the strip recipe leaves the underscore spelling of a managed forwarded name | minor | `doc/forwarded-header-resolution.adoc:403-474` |
| L3-2 `isOtherSpellingOfAny` skips a `null` managed name behind a case-only match | minor | `M/security/validation/HeaderNameFold.java:140` |
| L1-1 the spec presumed a per-family configuration | minor | spec deliverable 3 |
| L1-2 the allow-list fold widens acceptance | minor | `M/security/validation/AllowBlockListStage.java:216` |
| L1-3, L3-3 to L3-8 | info | as listed above |

## Metrics and Anomalies

- Tokens: `unknown` (`missing_keys: total_tokens`, landing `complete: false`).
- Duration: landing message 2026-12-25T23:19:01Z.
- Anomalies: the first head let the forwarded resolver inherit the script-scheme check (found by CodeRabbit,
  fixed in `0f0da6a`); executor 0.1.2319 against lane 0.1.2322 to 0.1.2329; `surface_delta` unmeasured.

## Routing and Merge Behavior

- Review: CodeRabbit reviewed the early heads; `0f0da6a`, `9c710e7`, `e41c7d5`, `01baff6` and `aeae096` were
  reviewed by no reviewer in full (rate limit), `0f0da6a` verified by CodeRabbit on request. Sourcery refused
  the pull request for its size. Re-read on 2026-12-26: `unresolved_review_threads` 0 (agrees);
  `review_body_findings_total` 0 against the landing's 11, its own count as the `land-spec` runbook tells a
  run to report it. `review_body_findings_handled` 11: **not re-verified**.
- CI/merge: merge queue, merge-group run 51862283007 green; no conflict reported.
- Halt-answer provenance: none.
- Sonar: landing `sonar_open_new_issues=0`; not re-read after the merge.

## Reconciliation Actions

- [x] row `status` → `shipped`; `pr` 336; `landing` `landings/PLAN-02.md`; `plan_marshall_plan_id` `02-header-and-forwarded-hardening`
- [x] claim verdicts persisted on the spec (claims 0-5), producer `cui-http-3-4-gateway-contract/analyze`
- [x] epic.md narrative reconciled
- [x] resume anchor updated; `queue-view.md` regenerated and committed with the row change

## Follow-Ups

Routing under the `consolidating` profile (`standards/plan-profiles/consolidating.md`): the landing carried
only minors and infos, so this record closes them and no plan is staged. With PLAN-02 every plan of the epic
has landed. What remains is outside the queue: the 3.4 release by the operator and the two notices.
