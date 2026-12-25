# PLAN-01: A canonical-path contract a proxy can route and forward on

epic: cui-http-3-4-gateway-contract
workstream: WS-01

> Staged plan spec — one shippable unit of work, implemented through `/land-spec` (runbook lane).
> This spec is SELF-SUFFICIENT: the emitted command is a one-line pointer and carries no brief.
> See `persona-plan-orchestrator/standards/orchestration-model.md` for the tier and hand-off contract.

## Objective

Give a reverse proxy what it needs from the URL-path pipeline in cui-http 3.4. Today `validate` returns only
the decoded, normalised path, so a caller that routes on that value has nothing safe to forward: it either
forwards the decoded form (which changes `%25`, `%20`, `%7C` and non-ASCII bytes on the wire) or validates
the decoded form a second time (which rejects ordinary paths). API Sheriff does both and adds a hand-written
denylist that misses `%3B`. This plan adds a result that carries both forms, a way to check an
already-decoded value without decoding it again, and matrix-parameter rejection, so the consumer can delete
its own guard.

## Deliverables

1. **Canonical-path result with both forms.** Add an additive entry point on the URL-path pipeline that returns
   a value object holding (a) the decoded, normalised path to route and authorise on, and (b) the validated
   wire form to forward: the normalised path with every octet that must be escaped in an RFC 3986 path segment
   percent-encoded again, upper-case hex, so that decoding (b) once yields exactly (a). The existing
   `Optional<String> validate(String)` stays and keeps its result. The round-trip property `decode(wire) ==
   decoded` and `validate(wire).decoded == decoded` holds for every accepted input, including `%25`, `%20`,
   `%7C`, UTF-8 multi-byte sequences and a literal `+`.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety, pm-dev-java:javadoc
   - Persona: security-expert
2. **Validation of an already-decoded value.** Add a way to run the post-decode checks (traversal, control
   characters, blocked patterns, length, nesting) on a value that is already decoded, without the decoding
   stage running again: either a pipeline mode or a factory method, named so that the two inputs cannot be
   confused at the call site. A decoded path containing a literal `%`, a space or an umlaut is accepted when it
   is otherwise safe; a decoded path containing `..` segments, a NUL or a control character is rejected with
   the same failure type the encoded form gets.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, pm-dev-java:javadoc
   - Persona: security-expert
3. **Matrix-parameter rejection.** Reject a path that carries a path parameter in any segment — a literal
   `;` and its encoded forms `%3B` / `%3b`, including the double-encoded form where double encoding is
   refused — with a new failure type `MATRIX_PARAMETER_DETECTED`, governed by one new configuration flag
   (`allowPathParameters`). `strict()` and `paranoid()` refuse; `lenient()` admits. The verdict is the same
   for the raw and the encoded spelling (ADR-0017). Record the decision as a new ADR next to ADR-0029.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-security, plan-marshall:manage-adr
   - Persona: security-expert
4. **Attack and legitimate corpus.** Extend the attack databases and generators shipped in the `generators`
   classifier: matrix-parameter route-escape cases (`/public/..;/admin`, `/api%3Bx=1/admin`,
   `/a;jsessionid=1/b`), wire-form round-trip cases, and legitimate paths with spaces, umlauts, percent signs
   and pipes that must survive both the encoded and the already-decoded validation. Each new database entry is
   verified structurally (ADR-0009).
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing, pm-dev-java-cui:cui-http-testing
   - Persona: module-tester
5. **Documentation and upgrade notes for 3.4.** Describe the two-form result, the decoded-input validation and
   the new flag in `doc/security-readme.adoc` and `doc/http-security/configuration.adoc`, add a 3.4 section to
   `doc/upgrade-notes.adoc` that states what a consumer with its own `;` denylist can delete, and document any
   new log message in `doc/LogMessages.adoc`.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter

**Done when:**

- A test that validates `/files/a%20b%25c%7Cd/%C3%BC` obtains a decoded form and a wire form whose single
  decode equals the decoded form; the test fails at `f96ce2e` (the result type does not exist) and passes after.
- A test that validates the already-decoded `/files/a b%c|d/ü` through the new decoded-input entry accepts it,
  and rejects the already-decoded `/files/../etc`; fails at `f96ce2e` and passes after.
- `/public/..;/admin`, `/api%3Bx=1/admin` and `/api%3bx=1/admin` are rejected with
  `MATRIX_PARAMETER_DETECTED` under `strict()` and `paranoid()` and accepted under `lenient()`; fails at
  `f96ce2e` and passes after.
- Every existing test of `URLPathValidationPipelineTest` and of the attack databases holds at `f96ce2e` and
  after, apart from cases that carried a `;` under `strict()` and are named in the pull request description.
- The quality gate and the full verify are green, and the tree carries no unattributed gate churn.
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to review,
  with the rules left open named. A failed read is recorded as `unknown`, never as `0`.

## Standing Constraints

- Target version is 3.4; `.github/project.yml` already names `next-version: 3.4-SNAPSHOT`. This plan does not
  cut the release.
- The published API grows additively (ADR-0008): no existing public method changes its signature or result. A
  new `SecurityConfiguration` record component and a new `UrlSecurityFailureType` constant are the same kind
  of change 3.3 made and are listed in the upgrade notes.
- A security preset never sets `caseSensitiveComparison` to true (ADR-0012), and a decoding gate never creates
  a raw-versus-encoded verdict asymmetry (ADR-0017).
- No new dependency. Build through the executor only.
- Tests: JUnit 5, CUI generators, no Mockito, PowerMock or Hamcrest; every new rejection has a legitimate
  counterpart that is accepted.
- Sonar: an open finding is fixed in a pushed commit, or dismissed only on the operator's selection, recorded
  as `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. An `undecidable` read blocks the merge.

## Claim Labels

- OBSERVED: the URL-path pipeline runs length, character, pattern, decoding, normalisation and pattern stages and returns the decoded, normalised value only — read at `cui-http-core/src/main/java/de/cuioss/http/security/pipeline/URLPathValidationPipeline.java` § `createStages` (lines 129-135) and `cui-http-core/src/main/java/de/cuioss/http/security/core/HttpSecurityValidator.java` § `validate` (line 124)
  - verdict: corroborated | checked_at: 88990dc | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: URLPathValidationPipeline.java:224 six stages; base validate returned the decoded value only
- OBSERVED: no stage or failure type in 3.3 names a matrix or path parameter; `UrlSecurityFailureType` ends with `ENCODED_PATH_SEPARATOR` — read at `cui-http-core/src/main/java/de/cuioss/http/security/core/UrlSecurityFailureType.java` § `ENCODED_PATH_SEPARATOR` (line 149)
  - verdict: contradicted | checked_at: 88990dc | by: cui-http-3-4-gateway-contract/analyze | rescoped: no | evidence: the failure-type half holds, but NormalizationStage.java:245 and PatternMatchingStage.java:261 already named the ..; path parameter
- OBSERVED: `SecurityConfiguration` is a record with `allowEncodedPathSeparators` and no path-parameter flag — read at `cui-http-core/src/main/java/de/cuioss/http/security/config/SecurityConfiguration.java` § record header
  - verdict: corroborated | checked_at: 88990dc | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: base record had no path-parameter flag; added at SecurityConfiguration.java:205 by 88990dc
- OBSERVED: API Sheriff routes on the decoded value, forwards it without re-encoding, and re-validates it on a route with its own security filter (findings QR-003, QR-011, QR-012, QR-017, QR-047, QR-052, QR-188) — read at API Sheriff `.plan/orchestrator/quality-report-2026-12/archive/quality-report/security-review.adoc` § `_cui_http_dependency` and `.plan/orchestrator/quality-report-2026-12/archive/quality-report/findings.adoc` § `QR-003`
  - verdict: unverifiable | checked_at: 88990dc | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: API Sheriff repository not read by this analysis
- HYPOTHESIS: the normalisation stage output can be re-encoded segment by segment without a second pass over the raw input — confirm/refute at `cui-http-core/src/main/java/de/cuioss/http/security/validation/NormalizationStage.java` § `validate` (verify-at-outline)
  - verdict: corroborated | checked_at: 88990dc | by: cui-http-3-4-gateway-contract/analyze | rescoped: n/a | evidence: wire form rebuilt from the normalisation output alone, URLPathValidationPipeline.java:402
- HYPOTHESIS: the post-decode checks are separable from `DecodingStage` so that a decoded-input mode needs no copy of them — confirm/refute at `cui-http-core/src/main/java/de/cuioss/http/security/validation/DecodingStage.java` § `validate` and `cui-http-core/src/main/java/de/cuioss/http/security/validation/PatternMatchingStage.java` § `validate` (verify-at-outline)
  - verdict: contradicted | checked_at: 88990dc | by: cui-http-3-4-gateway-contract/analyze | rescoped: no | evidence: post-decode checks are inline and private in DecodingStage.java:270-368; the plan encoded first and ran all stages instead
- HYPOTHESIS: no existing attack or legitimate database entry relies on `;` being accepted under `strict()` — confirm/refute at `cui-http-core/src/test/java/de/cuioss/http/security/database/LegitimatePathPatternsDatabase.java` § entries and `cui-http-core/src/test/java/de/cuioss/http/security/database/PathParameterTraversalAttackDatabase.java` § entries (verify-at-outline)
  - verdict: contradicted | checked_at: 88990dc | by: cui-http-3-4-gateway-contract/analyze | rescoped: no | evidence: EdgeCaseValidURLsDatabase.SEMICOLON_PARAMS relied on ; (removed, upgrade-notes.adoc:155); DotDotSegmentTraversalAttackTest.java:355

## Expected Surface

- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/security/pipeline/URLPathValidationPipeline.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/security/pipeline/PipelineFactory.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/security/validation/DecodingStage.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/security/validation/NormalizationStage.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/security/validation/PatternMatchingStage.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/security/core/UrlSecurityFailureType.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/security/config/SecurityConfiguration.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/security/config/SecurityConfigurationBuilder.java`
- OBSERVED: `cui-http-core/src/main/java/de/cuioss/http/security/config/SecurityDefaults.java`
- HYPOTHESIS: `cui-http-core/src/main/java/de/cuioss/http/security/data/`
- OBSERVED: `cui-http-core/src/test/java/de/cuioss/http/security/pipeline/URLPathValidationPipelineTest.java`
- OBSERVED: `cui-http-core/src/test/java/de/cuioss/http/security/pipeline/PipelineFactoryTest.java`
- OBSERVED: `cui-http-core/src/test/java/de/cuioss/http/security/database/`
- OBSERVED: `cui-http-core/src/test/java/de/cuioss/http/security/generators/url/`
- OBSERVED: `cui-http-core/src/test/java/de/cuioss/http/security/tests/`
- OBSERVED: `cui-http-core/src/test/java/de/cuioss/http/security/config/`
- OBSERVED: `doc/security-readme.adoc`
- OBSERVED: `doc/http-security/configuration.adoc`
- OBSERVED: `doc/adr/`
- OBSERVED: `doc/upgrade-notes.adoc` [append]
- OBSERVED: `doc/LogMessages.adoc` [append]

## Dependencies and Sequencing

- Depends on: none
- Overlaps with: PLAN-02 on `SecurityConfiguration.java`, `SecurityConfigurationBuilder.java`,
  `SecurityDefaults.java`, `UrlSecurityFailureType.java` and the appended documents. Running both at once
  raises the overlap question; the second to land rebases the record component list.
- Adjacent to: the HTTP client packages (`de.cuioss.http.client`), untouched.

## Hand-Off Command

```text
/land-spec .plan/orchestrator/cui-http-3-4-gateway-contract/plans/PLAN-01-canonical-path-contract.md
```

Append `effort=<level>` to name the effort. The queue row's lane is `runbook`.

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
