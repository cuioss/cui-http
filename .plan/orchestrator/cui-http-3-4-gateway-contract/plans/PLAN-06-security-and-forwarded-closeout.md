# PLAN-06: Security and forwarded closeout for 3.4: fold contract, strip recipe, path contract documents

epic: cui-http-3-4-gateway-contract
workstream: WS-01

> Staged plan spec — one shippable unit of work, implemented through `/land-spec` (runbook lane).
> This spec is SELF-SUFFICIENT: the emitted command is a one-line pointer and carries no brief.
> See `persona-plan-orchestrator/standards/orchestration-model.md` for the tier and hand-off contract.

## Objective

Close, before 3.4 is cut, the minor points the readings of the merged PLAN-01 (pull request 326) and PLAN-02
(pull request 336) left in the security and forwarded packages and their documents. None is a blocker. One
is the smuggling case the epic set out to close, left open in the documented recipe: a gateway that strips
what `unmanagedHeaderNames()` returns still forwards the underscore spelling of a header its proxy manages.
The rest are statements in Javadoc and documents that the code does not bear. The epic's ledger is not read
after it is archived, so what this plan does not take up is dropped.

## Deliverables

1. **Header fold and forwarded families.** (a) `HeaderNameFold.isOtherSpellingOfAny` throws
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
2. **Path pipeline: statements and one comparison.** (a) The Javadoc of `validateWirePath` names both cases
   in which it rejects what `validate` accepts (a raw character, and a length the NFKC expansion exceeds), and
   says that NFKC folding rewrites the forwarded path (`/%EF%BD%81dmin` yields `/admin`). (b) The Javadoc of
   `allowPathParameters` names the stages that read it. (c) `CanonicalPath.decoded` says what holds for a
   scheme-bearing input. (d) The sentence "every earlier detection keeps its own type" names its exception
   for a `..;` segment. (e) Under a configuration that admits path parameters, a blocked path segment is also
   found when it carries a parameter (`/config/etc;x/settings` with `etc` blocked). (f)
   `CanonicalPathTestCase` in the `generators` classifier gets a usage example.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:javadoc
   - Persona: security-expert
3. **Documents and upgrade notes.** `doc/http-security/configuration.adoc` describes the two-form result of
   the path pipeline and the validation of an already decoded input. The 3.4 upgrade notes name: the
   allow-list written with the underscore spelling among the affected; that a directly constructed
   `HEADER_VALUE` pattern stage now rejects under the flag and the header-value pipeline has three stages;
   that a free-text header value starting with `javascript:` is refused under `strict()` and `paranoid()`;
   and the two combinations no preset has under which the script-scheme check passes a value (a non-ASCII
   blank in front under `allowExtendedAscii`, another letter case under `caseSensitiveComparison`).
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter

**Done when:**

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
- The published API grows additively (ADR-0008). No new dependency. Build through the executor only.
- The forwarded resolver keeps its fail-closed rules (ADR-0002, ADR-0021, ADR-0027); nothing here changes a
  resolution result.
- `..;` stays rejected under every configuration (ADR-0028); a pattern literal enforced by a named preset is
  decidable from the HTTP component alone (ADR-0015).
- Tests: JUnit 5, CUI generators, no Mockito, PowerMock or Hamcrest; every new rejection has a legitimate
  counterpart that is accepted.
- Sonar: an open finding is fixed in a pushed commit, or dismissed only on the operator's selection.

## Claim Labels

- OBSERVED: `isOtherSpellingOfAny` returns `false` on a case-only match inside the loop, before a later `null` element is reached — read at `cui-http-core/src/main/java/de/cuioss/http/security/validation/HeaderNameFold.java` § `isOtherSpellingOfAny` (lines 135-141)
- OBSERVED: the managed-families Javadoc tells the caller to remove the unmanaged names in folded form and says nothing about another spelling of a managed name — read at `cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedResolverConfig.java` § class Javadoc "Managed families" (lines 48-64)
- OBSERVED: the forwarded document gives the same recipe — read at `doc/forwarded-header-resolution.adoc` § the section on `unmanagedHeaderNames()` (lines 436-441)
- OBSERVED: the Javadoc of `allowPathParameters` says it is consulted by `DecodingStage` — read at `cui-http-core/src/main/java/de/cuioss/http/security/config/SecurityConfigurationBuilder.java` § `allowPathParameters` (line 425)
- OBSERVED: the Javadoc of `validateWirePath` names one case in which it rejects what `validate` accepts — read at `cui-http-core/src/main/java/de/cuioss/http/security/pipeline/URLPathValidationPipeline.java` § `validateWirePath` (line 253)
- OBSERVED: `CanonicalPath.decoded` is documented as dot-segment-normalised without a restriction — read at `cui-http-core/src/main/java/de/cuioss/http/security/data/CanonicalPath.java` § record Javadoc (line 55)
- OBSERVED: the configuration page mentions `validateWirePath` once and does not describe the two-form result — read at `doc/http-security/configuration.adoc` (line 116)
- HYPOTHESIS: the configuration offers no accessor for the header names of the managed families — confirm/refute at `cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedResolverConfig.java` § `managedFamilies()` and `cui-http-core/src/main/java/de/cuioss/http/forwarded/ForwardedHeaderFamily.java` § `headerNames()` (verify-at-outline)
- HYPOTHESIS: the block-list of path patterns compares whole segments, so `etc;x` does not match a blocked `etc` — confirm/refute at `cui-http-core/src/main/java/de/cuioss/http/security/validation/PatternMatchingStage.java` § the blocked-path-pattern check (verify-at-outline)
- HYPOTHESIS: under `strict()` an input whose NFKC expansion exceeds the path limit is accepted by `validate` and rejected by `validateWirePath` — confirm/refute with a test at `cui-http-core/src/test/java/de/cuioss/http/security/pipeline/URLPathCanonicalPathTest.java` (verify-at-outline)

## Expected Surface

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
- Overlaps with: PLAN-05 on `doc/upgrade-notes.adoc` only (appended); no shared source or test file.
- Adjacent to: the client packages, untouched.

## Hand-Off Command

```text
/land-spec .plan/orchestrator/cui-http-3-4-gateway-contract/plans/PLAN-06-security-and-forwarded-closeout.md
```

Append `effort=<level>` to name the effort. The queue row's lane is `runbook`.

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
