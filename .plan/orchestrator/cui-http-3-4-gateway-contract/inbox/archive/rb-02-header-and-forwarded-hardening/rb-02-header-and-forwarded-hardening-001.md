envelope_version=1
sender_type=plan
sender_id=rb-02-header-and-forwarded-hardening
epic=cui-http-3-4-gateway-contract
kind=landing
created=2026-12-25T23:19:01Z

```landing-facts
schema=landing-facts/1
plan_id=rb-02-header-and-forwarded-hardening
epic=cui-http-3-4-gateway-contract
pr=#336
merge_state=merged
cleanup_owed=false
deliverables_total=5
deliverables_done=5
total_tokens=unknown
harness=claude
model=claude-fable-5-2
effort=not-named
plugin_version=0.1.2319
steps=setup:done,implement:done,build-gate:done,self-review:clear,pr:done,reviews:done,merge:done
unresolved_review_threads=0
review_body_findings_total=11
review_body_findings_handled=11
sonar_open_new_issues=0
```

# Landing: PLAN-02 header and forwarded hardening

Pull request #336, merged through the merge queue as `36b4ac2` on `main`. The three workflow runs
of the merge commit (Maven Build, CodeQL, Scorecard) are green. The pull request did not touch
`.github/project.yml`; no Release run started and no tag was created.

## Deliverables

1. **Header-name folding** — done. `HeaderNameFold` (`fold`, `sameFolded`,
   `isOtherSpellingOfAny`), public, `@since 3.4`. `AllowBlockListStage` compares header names in
   the folded form for `allowedHeaderNames` and `blockedHeaderNames`.
2. **Header-value pattern stage** — done. `HTTPHeaderValidationPipeline` runs
   `PatternMatchingStage` for `HEADER_VALUE`; its one check is a leading `javascript:` or
   `vbscript:` (`SecurityDefaults.HEADER_VALUE_SCRIPT_SCHEMES`) under `failOnSuspiciousPatterns`.
3. **Forwarded family** — done. `ForwardedHeaderFamily`,
   `ForwardedResolverConfig.Builder.managedFamilies(...)`, `managedFamilies()` and
   `unmanagedHeaderNames()`; the precondition is stated in the resolver Javadoc and in
   `doc/forwarded-header-resolution.adoc`.
4. **Corpus in the `generators` classifier** — done. Generators
   `HeaderNameSpellingAttackGenerator`, `HeaderValueScriptSchemeAttackGenerator`; databases
   `HeaderNameSmugglingAttackDatabase` (16), `HeaderValuePatternAttackDatabase` (13),
   `LegitimateHeaderValuesDatabase` (17), `LegitimateHeaderNamesDatabase` (11);
   `ValidHTTPHeaderValueGenerator` gained Accept, Cookie and Referer-with-query values.
5. **Documentation and 3.4 upgrade notes** — done. `doc/upgrade-notes.adoc` (two entries),
   `doc/security-readme.adoc`, `doc/forwarded-header-resolution.adoc`, the `doc/http-security`
   pages, `README.adoc`, `CLAUDE.md`, `agents.md`.

Every "Done when" is met as written; the evidence is in the body of #336. Final gate values at
the head `aeae096`: `verify -Ppre-commit` green with 23643 tests and no rewrite, all checks green,
Sonar 0 open issues and 0 hotspots with the quality gate OK (new-code coverage 100 %), review gate
`merge_allowed: true`.

## Hypotheses

- **H1, one place decides the allow/block match** — confirmed:
  `AllowBlockListStage.canonicalise`.
- **H2, the managed forwarded names are derivable from `ForwardedResolverConfig`** — refuted. The
  configuration had no notion of a family and the resolver reads all three families under every
  configuration. Corrected in the work: the configuration gained the declaration
  `managedFamilies` (default: all three, so the unmanaged set is empty by default). It is
  information only; no resolution result depends on it
  (`ForwardedManagedFamiliesTest.declarationChangesNoResult`).
- **H3, no fold helper exists** — confirmed.

## Findings

- The first head let the forwarded resolver inherit the new script-scheme check, because the
  resolver built its sanitization through `PipelineFactory.createHeaderValuePipeline`. Under a
  `securityConfig` with `failOnSuspiciousPatterns`, `X-Forwarded-Host: javascript:8443` lost host
  and port and `X-Forwarded-Prefix: javascript:app` its prefix. That broke the standing constraint
  that no resolution result changes. CodeRabbit found it; fixed in `0f0da6a`: the resolver composes
  the length and the character stage itself (`ForwardedValueSanitizer`, package-private).
  Consequence for later plans: a stage added to the header-value pipeline no longer reaches the
  forwarded resolver.
- The pre-pull-request review found that the header-value check lowercased the whole value before
  it read the flag; it now returns first and reads only the leading characters.
- `NfkcFoldClaimInvariantTest` scans every source comment that names "fold" beside a `U+XXXX`
  code point and requires a registered claim; a Javadoc sentence of `HeaderNameFold` tripped it.
- Sonar's first analysis listed two `java:S5778` findings in a test although the pre-review had
  read the file as clean: a getter call inside an `assertThrows` lambda counts as a second call.

## Decisions taken without asking

- The fold lowercases ASCII letters only; the Kelvin sign does not fold to `k`. Noted in the
  upgrade notes.
- `isOtherSpellingOfAny` answers `false` for a difference in letter case alone: that is the
  managed name itself (RFC 9110, Section 5.1).
- The header-value scheme set is `javascript:` and `vbscript:` only, in a new constant, not the
  four schemes of the path check: `data:` and `file:` are legitimate header content (ADR-0015).
- An empty `managedFamilies` is rejected with `IllegalArgumentException`.
- `ContentTypeValidationPipeline` runs no pattern stage.
- `doc/LogMessages.adoc` is unchanged, although the expected surface lists it: no log message was
  added.
- Declined review findings, each answered on the pull request: deriving the database inventories
  and the generator registry by reflection (the package convention is a declared list guarded by
  an inventory test; the two legitimate databases received that guard in `e41c7d5`), and deriving
  the expected names of `ForwardedManagedFamiliesTest` from the enum (the literals are the
  acceptance criterion). Three CodeQL notes "exposing internal representation" were answered as
  not applicable: the sets are unmodifiable.
- Commits no reviewer reviewed in full: `0f0da6a`, `9c710e7`, `e41c7d5`, `01baff6`, `aeae096`.
  CodeRabbit allows one review per hour and skipped these heads. On request in a comment it
  verified `0f0da6a` by reading the source and named one coverage gap, closed in `aeae096`.
- The commit trailer is the attribution of the session, not the one `resolve` gives.
- Executor skew accepted under the owner's rule: executor 0.1.2319, lane 0.1.2322 at the start and
  0.1.2329 at the end.
- Sourcery refused the pull request for its size (3438 changed lines); it is an optional reviewer.

## Questions asked

None.

## Residue

- `review-gate` reported `review_body_findings_total: 0`; my own count is 11: two architecture
  findings and eight additional comments in the body of CodeRabbit's review, and one coverage
  remark in its verification comment. All are answered in comments on the pull request.
- A stack that maps every non-alphanumeric character of a header name to `_` reads `X.User.Id`
  as the managed name; the fold covers `_` and `-` only, as the spec fixes it.
  `LegitimateHeaderNamesDatabase` holds that name as an entry outside the fold.
- With `allowExtendedAscii` and `failOnSuspiciousPatterns` together, which no preset combines, a
  value that starts with a non-ASCII blank before `javascript:` passes the scheme check.
- The builder accepts `managedFamilies({X_FORWARDED})` beside `deFactoPrecedence(X_PROXY)`, a
  precedence for a family declared unmanaged; the declaration is information only, so nothing
  breaks, and no cross-check was added.
- The list of managed names exists twice in the corpus, in `HeaderNameSpellingAttackGenerator` and
  in `HeaderNameSmugglingAttackDatabase`, so that neither depends on the other.
