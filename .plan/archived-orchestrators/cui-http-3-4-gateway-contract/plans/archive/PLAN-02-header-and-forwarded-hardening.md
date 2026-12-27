# PLAN-02: Header-name folding, header-value patterns and forwarded-family handling

epic: cui-http-3-4-gateway-contract
workstream: WS-01

> Staged plan spec — one shippable unit of work, implemented through `/land-spec` (runbook lane).
> This spec is SELF-SUFFICIENT: the emitted command is a one-line pointer and carries no brief.
> See `persona-plan-orchestrator/standards/orchestration-model.md` for the tier and hand-off contract.

## Objective

Close three header-side gaps a gateway otherwise has to cover by hand. A client can send `X_User_Id` where an
operator manages `X-User-Id`, and many upstream stacks read both as one name; the header pipeline has no
answer to that. The header pipeline runs length and character checks only, although consumers document a
pattern check. And the forwarded resolver presumes the ingress strips the header family it does not manage,
without offering the caller the list of names to strip. This plan adds all three to cui-http 3.4.

## Deliverables

1. **Header-name folding.** Add a public, documented function that folds a header name to its comparison form
   (ASCII lower case, `_` and `-` treated as one character) and a collision check over a set of managed names:
   given the managed names and an incoming name, report whether the incoming name is a different spelling of a
   managed one. `allowedHeaderNames` and `blockedHeaderNames` matching uses the folded form, so a blocked
   `X-User-Id` also blocks `X_User_Id` and `x_user-id`.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:javadoc
   - Persona: security-expert
2. **Header-value pattern stage.** Add a `PatternMatchingStage` for `HEADER_VALUE` to the header pipeline,
   restricted to patterns decidable from the header value alone (ADR-0015), and governed by the existing
   `failOnSuspiciousPatterns` flag. Legitimate values (`Accept`, `User-Agent`, `Cookie`, `Authorization`
   with a bearer token, `Referer` with a query string) from the valid-value generator are accepted under every
   preset.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security
   - Persona: security-expert
3. **Forwarded family: names to strip.** Expose from `de.cuioss.http.forwarded` the set of header names a
   resolver configuration does not consume (the unmanaged family), in folded form, so a proxy can remove them
   before forwarding, and state in the resolver's Javadoc and `doc/forwarded-header-resolution.adoc` that the
   resolver's result is trustworthy only when the front proxy overwrites or strips the managed family, since
   some proxies let a client suppress an appended header.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:javadoc
   - Persona: security-expert
4. **Attack and legitimate corpus.** Extend the header generators and attack databases in the `generators`
   classifier: underscore and mixed-case spellings of managed names, identity-header smuggling cases
   (`X_Forwarded_For`, `X_User_Id`, `x_http_method_override`), header-value pattern attacks, and the legitimate
   values that must stay accepted.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing, pm-dev-java-cui:cui-http-testing
   - Persona: module-tester
5. **Documentation and upgrade notes for 3.4.** Describe the folding function, the header-value pattern stage
   and the unmanaged-family accessor in `doc/security-readme.adoc` and
   `doc/forwarded-header-resolution.adoc`, and add them to the 3.4 section of `doc/upgrade-notes.adoc`,
   stating which previously accepted header values are now refused under `strict()`.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter

**Done when:**

- With `blockedHeaderNames = {X-User-Id}`, the names `X_User_Id`, `x-user_id` and `X-USER-ID` are all
  refused, and `X-User-Ident` is accepted; the test fails at `f96ce2e` for the underscore spellings and passes
  after.
- A header value carrying a pattern the stage names is refused under `strict()` with
  `SUSPICIOUS_PATTERN_DETECTED`; fails at `f96ce2e` and passes after.
- Every value of `ValidHTTPHeaderValueGenerator` is accepted under `strict()`, `paranoid()` and
  `lenient()` — holds at `f96ce2e` and after.
- For a resolver configured for `X-Forwarded-*` only, the unmanaged set contains `forwarded`; for one
  configured for RFC 7239 only, it contains the `x-forwarded-*` names; fails at `f96ce2e` (no accessor) and
  passes after.
- Every existing test under `cui-http-core/src/test/java/de/cuioss/http/forwarded/` holds at `f96ce2e` and after, unchanged.
- The quality gate and the full verify are green, and the tree carries no unattributed gate churn.
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to review,
  with the rules left open named. A failed read is recorded as `unknown`, never as `0`.

## Standing Constraints

- Target version is 3.4; this plan does not cut the release.
- The published API grows additively (ADR-0008). The fold applied to allow/block-list matching is a behaviour
  change and is listed in the upgrade notes.
- Header and cookie character gates stay independent of preset flags where no later stage can re-check them
  (ADR-0020); a pattern literal enforced by a named preset is decidable from the HTTP component alone
  (ADR-0015); a non-failing pattern match is not observed (ADR-0006).
- The forwarded resolver keeps its fail-closed rules (ADR-0002, ADR-0021, ADR-0027); the new accessor adds
  information and changes no resolution result.
- No new dependency. Build through the executor only.
- Tests: JUnit 5, CUI generators, no Mockito, PowerMock or Hamcrest; every new rejection has a legitimate
  counterpart that is accepted.
- Sonar: an open finding is fixed in a pushed commit, or dismissed only on the operator's selection, recorded
  as `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. An `undecidable` read blocks the merge.

## Claim Labels

- OBSERVED: the header pipeline consists of a length stage and a character stage only — read at `cui-http-core/src/main/java/de/cuioss/http/security/pipeline/HTTPHeaderValidationPipeline.java` § `createStages` (lines 144-145)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: at 36b4ac2^ HTTPHeaderValidationPipeline.java:144-145 built a length and a character stage only; the pattern stage arrived in 36b4ac2
- OBSERVED: the forwarded resolver's Javadoc presumes the ingress strips the family it does not manage — read at `cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderResolver.java` § class Javadoc (line 96)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: at 36b4ac2^ ForwardedHeaderResolver.java:96 presumed the ingress strips the other family, said about the precedence tie-breaker
- OBSERVED: API Sheriff findings QR-035 (underscore spelling of a managed header reaches the upstream), QR-194 (documented header pattern check does not exist) and QR-073 / QR-130 (forwarded-family stripping stated but not implemented) name these gaps — read at API Sheriff `.plan/orchestrator/quality-report-2026-12/archive/quality-report/findings.adoc` § `QR-035`, `QR-194`, `QR-073`, `QR-130`
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: API Sheriff findings.adoc:788 (QR-035), :1657 (QR-194), :1515 (QR-073), :1593 (QR-130) name these gaps
- HYPOTHESIS: allow/block-list matching of header names goes through one place that can apply the fold — confirm/refute at `cui-http-core/src/main/java/de/cuioss/http/security/validation/AllowBlockListStage.java` § `validate` (verify-at-outline)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: at 36b4ac2^ AllowBlockListStage.java:171,193,232,304 sent entries and values through canonicalise; the fold sits there now (:216-217)
- HYPOTHESIS: the set of managed forwarded header names is derivable from `ForwardedResolverConfig` without resolving a request — confirm/refute at `cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedResolverConfig.java` § record components and `cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderNames.java` § constants (verify-at-outline)
  - verdict: contradicted | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: no | evidence: at 36b4ac2^ ForwardedResolverConfig.java:108-113 had no family field and the resolver reads all three families; the run added the declaration managedFamilies
- HYPOTHESIS: no header-name folding helper exists yet in the security or forwarded packages — confirm/refute at `cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderNames.java` and `cui-http-core/src/main/java/de/cuioss/http/security/validation/CharacterValidationConstants.java` (verify-at-outline)
  - verdict: corroborated | checked_at: 36b4ac2 | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: no fold helper in main at 36b4ac2^; HeaderNameFold is new in 36b4ac2

## Expected Surface

- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/security/pipeline/HTTPHeaderValidationPipeline.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/security/validation/AllowBlockListStage.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/security/validation/PatternMatchingStage.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/security/config/SecurityDefaults.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderNames.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedResolverConfig.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderResolver.java`
- OBSERVED: `cui-http-core/src/test/java/de/cuioss/http/security/pipeline/HTTPHeaderValidationPipelineTest.java`
- OBSERVED: `cui-http-core/src/test/java/de/cuioss/http/security/pipeline/HeaderAndContentTypeEnforcementRegressionTest.java`
- OBSERVED: `cui-http-core/src/test/java/de/cuioss/http/security/generators/header/`
- OBSERVED: `cui-http-core/src/test/java/de/cuioss/http/security/validation/`
- OBSERVED: `cui-http-core/src/test/java/de/cuioss/http/forwarded/`
- HYPOTHESIS: `cui-http-core/src/test/java/de/cuioss/http/security/database/`
- OBSERVED: `doc/forwarded-header-resolution.adoc`
- OBSERVED: `doc/security-readme.adoc`
- OBSERVED: `doc/upgrade-notes.adoc` [append]
- OBSERVED: `doc/LogMessages.adoc` [append]

## Dependencies and Sequencing

- Depends on: none
- Overlaps with: PLAN-01 on `PatternMatchingStage.java`, `SecurityDefaults.java`,
  `doc/security-readme.adoc`, the attack-database directory and the appended documents. Running both at once
  raises the overlap question.
- Adjacent to: the cookie pipeline and `CookiePrefixValidationStage`, untouched.

## Hand-Off Command

```text
/land-spec .plan/orchestrator/cui-http-3-4-gateway-contract/plans/PLAN-02-header-and-forwarded-hardening.md
```

Append `effort=<level>` to name the effort. The queue row's lane is `runbook`.

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
