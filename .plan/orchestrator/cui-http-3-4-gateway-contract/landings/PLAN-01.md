# Landing Analysis: PLAN-01 — A canonical-path contract a proxy can route and forward on

epic: cui-http-3-4-gateway-contract
workstream: WS-01
pr: #326 (https://github.com/cuioss/cui-http/pull/326), merged through the merge queue as `88990dc671cb6e3e5ad2052e595b048118a8f301`

> Landing record for one shipped plan. Written by the `analyze` verb on 2026-12-25 from the inbox message
> `rb-01-canonical-path-contract-001.md`, after verifying its claims against git, the CI abstraction and the
> merged code. `M/` stands for `cui-http-core/src/main/java/de/cuioss/http/security/`, `T/` for
> `cui-http-core/src/test/java/de/cuioss/http/security/`.

## Deliverable Fidelity vs Spec

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1. Canonical-path result with both forms | shipped-as-specified | `M/data/CanonicalPath.java`, `M/pipeline/URLPathValidationPipeline.java:285` `validateWirePath`, 357-365; `T/pipeline/URLPathCanonicalPathTest.java:113`. `validate(String)` keeps its signature; it now applies the `;` policy (carved out by Done-when 4). |
| 2. Validation of an already-decoded value | shipped-modified | `validateDecodedPath` (`M/pipeline/URLPathValidationPipeline.java:336`) encodes first and runs every stage on the derived wire form, instead of skipping the decoding stage. A literal `%` followed by two hex digits is `DOUBLE_ENCODING`. |
| 3. Matrix-parameter rejection | shipped-modified | `M/validation/PathParameterPolicyStage.java:87` (new stage behind the six, not in `getStages()`), `MATRIX_PARAMETER_DETECTED`, `allowPathParameters`, ADR-0030. Deviation by the owner's answer: `/public/..;/admin` stays rejected under `lenient()` (ADR-0028) with `PATH_TRAVERSAL_DETECTED` (`T/tests/MatrixParameterAttackTest.java:156`). |
| 4. Attack and legitimate corpus | shipped-as-specified | `T/database/MatrixParameterAttackDatabase.java`, `CanonicalPathDatabase.java`, two generators, structural tests. |
| 5. Documentation and upgrade notes | shipped-modified | Upgrade notes, security readme, ADR done. `doc/http-security/configuration.adoc` documents the flag only: line 116 is its one mention of `validateWirePath`, none of `validateDecodedPath` or `CanonicalPath`. No log message was added, so `doc/LogMessages.adoc` is unchanged. |

Git confirms 47 files in `88990dc`; `DecodingStage.java` and `NormalizationStage.java` are not in the diff.

## Three-Layer Analysis

Read on three layers by one read-only leaf; the orchestrator re-read the points named below before writing
them. **By reading, no build, no test run, no write.**

- **Dispatch:** one read-only leaf per landing (`execution-context-level-3`) — reason: every full ship is read
  this way; this drain held one landing.
- **Verdict:** layer 1 findings; layer 2 findings; layer 3 findings. No blocker, and no defect that lets a bad
  path through.
- **Re-read by the orchestrator:** L1-7, L2-1, L2-2, L3-1, L3-3, and that `DecodingStage`, `NormalizationStage`
  and `doc/LogMessages.adoc` are unchanged. Every other row is the leaf's reading and stands as an unverified
  lead.

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence (file:line) |
|---------|-------|---------|----------|----------------------|
| L1-0 | 0: six stages, decoded value only | checked | confirms | `M/pipeline/URLPathValidationPipeline.java:224` |
| L1-1 | 1: no stage names a path parameter | checked | refutes | two stages already named the `..;` parameter: `M/validation/NormalizationStage.java:245`, `M/validation/PatternMatchingStage.java:261`; the failure-type half holds |
| L1-2 | 2: record without a path-parameter flag | checked | confirms | `M/config/SecurityConfiguration.java:204` |
| L1-3 | 3: API Sheriff findings | not_shown_by_reading | none | other repository |
| L1-4 | 4: the normalised output can be re-encoded | checked | confirms | `M/pipeline/URLPathValidationPipeline.java:402` |
| L1-5 | 5: post-decode checks are separable | checked | refutes | inline and private in `M/validation/DecodingStage.java:270-368`; the lane encoded first instead |
| L1-6 | 6: no database entry relies on `;` | checked | refutes | `EdgeCaseValidURLsDatabase.SEMICOLON_PARAMS` (removed, `doc/upgrade-notes.adoc:155`), `T/tests/DotDotSegmentTraversalAttackTest.java:355` |
| L1-7 | Done-when 3: `/public/..;/admin` accepted under `lenient()` | checked | refutes | conflicts with ADR-0028; the code keeps the ADR (`M/validation/PatternMatchingStage.java:433`). **major, a defect of the spec, resolved by the owner during the run** |
| L1-8 | deliverable 1 "validate keeps its result" against deliverable 3 | checked | refutes | `M/pipeline/URLPathValidationPipeline.java:199` |
| L1-9 | "additive" against a new record component | checked | refutes | `M/config/SecurityConfiguration.java:205`; disclosed at `doc/upgrade-notes.adoc:135` |

**Layer 1 verdict:** findings — 6 (one major in the spec, owner-resolved; the rest handled by the lane)

### Layer 2 — Implemented

| Deliverable | Code trace | Test that can fail | Unexplained file / unborne claim | Verdict |
|-------------|------------|--------------------|---------------------------------|---------|
| 1 | `URLPathValidationPipeline.java:285`, 357-365 | `URLPathCanonicalPathTest.java:113`, 442 | none | checked |
| 2 | `URLPathValidationPipeline.java:336` | `URLPathCanonicalPathTest.java:278`, 290, 307 | **L2-1 (minor):** the lane says a decoded value whose wire form the stages change is rejected; it is not — `/docs/./my file//v2` is accepted and returned normalised (`URLPathCanonicalPathTest.java:381`). `INVALID_ENCODING` fires only when the wire form validates to a different decoded path (`:360`) | checked |
| 3 | `PathParameterPolicyStage.java:87` | `MatrixParameterAttackTest.java:130` | none | checked |
| 4 | `MatrixParameterAttackDatabase.java:55`, `CanonicalPathDatabase.java:46` | `MatrixParameterAttackDatabaseTest.java:103`, `CanonicalPathDatabaseTest.java:111` | none | checked |
| 5 | `doc/upgrade-notes.adoc:112`, `doc/security-readme.adoc:51` | — | **L2-2 (minor):** `doc/http-security/configuration.adoc` lacks the two-form result and the decoded-input validation | checked |

No file of the diff is unexplained. **Layer 2 verdict:** findings — 2 (minor)

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 | `M/pipeline/URLPathValidationPipeline.java:253` | under `strict()`: `/` plus `%EF%B7%BA` twelve times | the Javadoc names the raw-character case as the one in which `validateWirePath` rejects what `validate` accepts; NFKC expansion is a second one (`PATH_TOO_LONG`). Fail-closed; the documented contract is wrong. The input is the leaf's, not run | minor |
| L3-2 | `M/pipeline/URLPathValidationPipeline.java:241`, `doc/security-readme.adoc:89` | `/%EF%BD%81dmin` under `strict()` | the wire form is `/admin`: NFKC folding rewrites the forwarded path, and `validateWirePath` does not say so. Route and forward still agree | minor |
| L3-3 | `M/config/SecurityConfigurationBuilder.java:425` | — | the Javadoc of `allowPathParameters` says it is consulted by `DecodingStage`; it is read by `PathParameterPolicyStage` and `PatternMatchingStage` | minor |
| L3-4 | `M/validation/PathParameterPolicyStage.java:46` | `/..;/a%2Fb` under `strict()` | "every earlier detection keeps its own type" does not hold for `..;` segments: `MATRIX_PARAMETER_DETECTED` instead of `ENCODED_PATH_SEPARATOR`. Still rejected | info |
| L3-5 | `M/data/CanonicalPath.java:55` | `http://h/./x` | `decoded` is documented as normalised, a scheme-bearing input is not normalised | info |
| L3-6 | `M/validation/PatternMatchingStage.java:551` | `paranoid().withPathParameters(true)`, `/config/etc;x/settings` | the block-list compares whole segments, so a parameter hides a blocked segment under an admitting configuration; predates the plan | info |

Confirmed by the reading: the round trip holds by construction and `validate(wire).decoded == decoded` is
enforced at run time (`:360`); the decoded entry bypasses no check; every spelling of `;` is covered; only
`lenient()` admits.

**Layer 3 not shown by reading:** the NFKC and length inputs above as a run; the round trip over generated
input; thread safety.

**Layer 3 verdict:** findings — 6 (three minor, three info)

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| CLAUDE.md | CuiLogger only; JUnit 5 only; JSpecify | conforms | no logging added; `URLPathCanonicalPathTest.java:29-49`; `URLPathValidationPipeline.java:285` |
| CLAUDE.md | public API Javadoc with examples | deviates | `T/database/CanonicalPathTestCase.java:36` (published, no example); L3-3 |
| ADR-0008 | additive API | deviates, disclosed | `SEMICOLON_PARAMS` removed, record constructor changed (`doc/upgrade-notes.adoc:135`, 155) |
| ADR-0009, 0010, 0012, 0017, 0028 | structural verification, fold claims, case sensitivity, raw/encoded symmetry, `..;` rejected | conforms | `MatrixParameterAttackDatabaseTest.java:103`, `NfkcFoldClaimInvariantTest.java:120`, `SecurityDefaults.java:342`, `PathParameterPolicyStage.java:91`, `PatternMatchingStage.java:433-449` |
| spec | no new dependency; legitimate counterpart for every rejection | conforms | no `pom.xml` in the diff; `MatrixParameterAttackTest.java:161` |
| CLAUDE.md | gate, verify, coverage, Sonar | not_shown_by_reading | lane: 21,876 tests, Sonar 0, new-code coverage 100.0 |

## Minors kept here (no deliverable)

| Finding | Severity | File:line |
|---------|----------|-----------|
| L3-1 Javadoc names one rejection case, there are two | minor | `M/pipeline/URLPathValidationPipeline.java:253` |
| L3-2 NFKC folding of the forwarded path not stated for `validateWirePath` | minor | `M/pipeline/URLPathValidationPipeline.java:241` |
| L3-3 builder Javadoc names the wrong stage | minor | `M/config/SecurityConfigurationBuilder.java:425` |
| L2-2 `configuration.adoc` lacks the two-form result | minor | `doc/http-security/configuration.adoc:116` |
| L2-1 lane misstatement on `INVALID_ENCODING` | minor | `M/pipeline/URLPathValidationPipeline.java:360` |
| L3-4 to L3-6, the two conformance deviations | info | as listed above |
| Lane residue: declined review suggestions (a case registry for the databases, a generated ADR index) | info | message § Residue |

## Metrics and Anomalies

- Tokens: `unknown` — the harness measured none (`missing_keys: total_tokens`, landing `complete: false`).
- Duration: merge 2026-12-25T19:13:07Z, landing message 19:22:46Z.
- Anomalies: every build waited 7 to 27 minutes for the one build-server slot; `main` moved four times, three
  needing a merge and a further gate run; executor skew at setup, none at the landing (0.1.2319).

## Routing and Merge Behavior

- Review: CodeRabbit two rounds; its last review is on `292d7bb`, so `26fc93a`, `29ff1e2` and `8ba235e` were
  seen by no reviewer. Sourcery skipped. Re-read at 2026-12-25T20:57:14Z: `unresolved_review_threads` 0
  (agrees); `review_body_findings_total` 0 against the landing's 9. The landing says itself that the gate
  parsed 0 and 9 is its own count: `undecidable` under the owner rule, the same misstatement of a machine-read
  key as in PLAN-03. `review_body_findings_handled` 9: the progress file has no `finding:` lines, **not
  re-verified**.
- CI/merge: merged through the merge queue. One conflict with PLAN-03 (pull request 327) in
  `doc/upgrade-notes.adoc`, resolved by one overview table — the append/append overlap the gate had counted
  (weight 0.5), no unpredicted collision.
- Surface: the diff went beyond the declared surface in `M/pipeline/AbstractValidationPipeline.java`,
  `M/validation/PathParameterPolicyStage.java` (new), `T/validation/`, `T/generators/encoding/`,
  `doc/http-security/` and `CLAUDE.md`. `T/validation/` is on PLAN-02's surface; PLAN-02 starts after this
  landing, so nothing collided.
- Halt-answer provenance: one question (`..;` under `lenient()`), answered by the owner in the lane's session;
  `answered_by` is not carried by the message, so it is recorded as stated by the lane, not authenticated.
- Sonar: landing `sonar_open_new_issues=0`; not re-read after the merge.

## Reconciliation Actions

- [x] row `status` → `shipped`; `pr` 326; `landing` `landings/PLAN-01.md`; `plan_marshall_plan_id` `01-canonical-path-contract`
- [x] claim verdicts persisted on the spec (claims 0-6), producer `cui-http-3-4-gateway-contract/analyze`
- [x] epic.md narrative reconciled; Open Defect for the incomplete landing (`total_tokens`)
- [x] resume anchor updated; `queue-view.md` regenerated and committed with the row change

## Follow-Ups

Routing under the `consolidating` profile (`standards/plan-profiles/consolidating.md`): the one major is a
defect of the spec's own Done-when, settled by the owner in favour of ADR-0028 before the merge; the code is
right, so nothing is planned. The lane's misstatement (L2-1) is stated here once. All other findings are
minors and infos and stay in this record. No deliverable was appended to PLAN-02 and no plan was staged.

- PLAN-02 is no longer held back: it is offered by the emit that follows this analysis.
