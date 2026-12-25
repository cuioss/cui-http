envelope_version=1
sender_type=plan
sender_id=rb-01-canonical-path-contract
epic=cui-http-3-4-gateway-contract
kind=landing
created=2026-12-25T19:22:46Z

```landing-facts
schema=landing-facts/1
plan_id=rb-01-canonical-path-contract
epic=cui-http-3-4-gateway-contract
pr=#326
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
review_body_findings_total=9
review_body_findings_handled=9
sonar_open_new_issues=0
```

# Landing: PLAN-01 canonical-path contract

Pull request: https://github.com/cuioss/cui-http/pull/326, merged through the merge queue as
`88990dc` (47 files). Final head `8ba235e`. Worktree removed, branch pruned locally and on the
remote, main checkout on `main` at `88990dc`.

## Deliverables

1. **Canonical-path result with both forms - met.** `CanonicalPath(decoded, wire)`;
   `URLPathValidationPipeline.validateWirePath(String)`; `PipelineFactory.createCanonicalUrlPathPipeline`.
   `/files/a%20b%25c%7Cd/%C3%BC` returns both forms, one decode of the wire form equals the decoded
   form, and re-validating the wire form returns the same decoded form (`URLPathCanonicalPathTest`,
   `CanonicalPathDatabaseTest`). `Optional<String> validate(String)` is unchanged.
2. **Validation of an already-decoded value - met.** `validateDecodedPath(String)` never decodes its
   input; it derives the wire form and runs the unchanged stages. `/files/a b%c|d/ü` accepted,
   `/files/../etc`, NUL and control characters rejected with the failure type of the encoded form.
3. **Matrix-parameter rejection - met, with the owner-decided deviation below.**
   `UrlSecurityFailureType.MATRIX_PARAMETER_DETECTED`, one flag `allowPathParameters`
   (`withPathParameters`), false for builder, `defaults()`, `strict()`, `paranoid()`, true for
   `lenient()`. `/api%3Bx=1/admin` and `/api%3bx=1/admin`: rejected with the new type under strict and
   paranoid, accepted under lenient. ADR-0030 next to ADR-0029.
4. **Attack and legitimate corpus in the `generators` classifier - met.** `MatrixParameterGenerator`,
   `DecodedURLPathGenerator`, `MatrixParameterAttackDatabase`, `CanonicalPathDatabase`, each entry
   verified structurally by its test.
5. **Documentation and upgrade notes for 3.4 - met.** `doc/upgrade-notes.adoc` (3.4: path parameter,
   API, test artifact), security readme, configuration, specification, requirements, ADR index,
   `CLAUDE.md` stage list.

Done-when evidence: the two first tests fail at `f96ce2e` and pass after (seen); existing tests hold,
the changed `;` cases are named in the pull request body; `verify -Ppre-commit` green on the tree of
the head and left it unchanged (21,876 tests); Sonar read at `8ba235e`: 0 issues, 0 hotspots, quality
gate OK, new-code coverage 100.0.

## Hypotheses

- H1 confirmed: `NormalizationStage.java:379` returns the normalised decoded string, so the pipeline
  result is the decoded form.
- H2 refuted: the post-decode checks are private to `DecodingStage`, so a decoded entry cannot skip
  the decode and reuse them. Design used instead: encode first, then run the unchanged stages.
- H3 refuted: one existing legitimate case relied on `;` (`EdgeCaseValidURLsDatabase.SEMICOLON_PARAMS`);
  it is removed and named in the upgrade notes.

## Findings

- **Spec against ADR-0028.** The spec's "Done when" has `/public/..;/admin` accepted under
  `lenient()`; ADR-0028 rejects `..;` under every preset. Asked; see Questions.
- **CodeRabbit round 1 (on `5ff5b5e`)**: with the `;` policy inside `DecodingStage`, a
  protocol-handler scheme with an encoded colon (`data%3Atext/html;base64`) and a configured
  block-list entry holding an encoded semicolon were reported as a path parameter instead of
  `SUSPICIOUS_PATTERN_DETECTED`. Fixed by moving the policy to `PathParameterPolicyStage`, applied
  by the pipeline behind its six stages. `DecodingStage` is unchanged against the base.
- CodeRabbit round 1: an overlong decoded path was encoded before it was rejected. Fixed: early
  `PATH_TOO_LONG`.
- CodeQL: nested class named like its supertype (`ArgumentsProvider`). Renamed `CaseProvider`.
- Sonar first analysis: one `java:S1117` in a test, removed with the restructuring.
- **CodeRabbit round 2 (on `292d7bb`)**: the policy field was rendered by `toString()`; my own
  search found that the class-level `@Getter` also generated a public `getPathParameterPolicy()`.
  Both closed, with a test seen failing first. The upgrade notes advised deleting a consumer's own
  `;` denylist without the condition that the pipeline sees the raw path; condition added there and
  in ADR-0030.
- Review-body findings, own count 9 (8 in round 1, 1 in round 2), all answered in pull request
  comments; `review-gate` parsed 0 of them. Four were declined with a reason: constant lists in two
  databases (the convention of every database of the module), generating the ADR index, a preset
  registry.
- Sourcery skipped this pull request (optional reviewer).

## Decisions taken without asking

- Decoded entry: encode first, validate the wire form; a decoded value whose wire form the stages
  change is rejected with `INVALID_ENCODING`.
- `defaults()` and the builder refuse path parameters, as strict and paranoid do.
- `%253B` keeps `DOUBLE_ENCODING`; fullwidth semicolon U+FF1B keeps `UNICODE_NORMALIZATION_CHANGED`.
- `MATRIX_PARAMETER_DETECTED` is classified structural, and is not covered by `isPathTraversalAttack()`.
- A fully percent-encoded `%2f%2e%2e;` keeps `PATH_TRAVERSAL_DETECTED`.
- Under an admitting configuration the wire form holds `;` where the request held `%3B` (built from
  the decoded form); documented and pinned by a test.
- `;` together with `%2F` reports `ENCODED_PATH_SEPARATOR` (the separator policy runs first).
- The policy is not an element of `getStages()`: the stage list and the existing stage-count tests
  stay as they are.
- An overlong decoded value reports `PATH_TOO_LONG` also when it holds an unpaired surrogate.
- `EdgeCaseValidURLsDatabase.SEMICOLON_PARAMS` removed; seven entries of
  `PathParameterTraversalAttackDatabase` now expect the new type.
- Conflict with #327 in `doc/upgrade-notes.adoc` resolved by one overview table for both sets of
  3.4 entries.
- Executor skew at setup (0.1.2316 against lane 0.1.2317, last number only): continued. At the
  landing both read 0.1.2319.
- **Commits no reviewer saw**: CodeRabbit's last review is on `292d7bb`. Not seen by it: `26fc93a`
  (merge of `main` with #327, including the upgrade-notes conflict resolution), `29ff1e2` (round-2
  fixes), `8ba235e` (merge of `main`, runbook and ledger only). Merged under
  `review_complete_after_handling`.

## Questions asked

- One: `/public/..;/admin` under `lenient()`. Answer: keep ADR-0028. `..;` stays rejected under every
  preset; strict, paranoid and defaults report `MATRIX_PARAMETER_DETECTED`, lenient keeps
  `PATH_TRAVERSAL_DETECTED`. This is the one "Done when" clause not met as written, by the owner's
  decision; it is named in the pull request body.

## Residue

- Nothing of the spec is left open.
- The declined review suggestions (a case registry for the databases, a generated ADR index) are
  possible follow-ups, not owed by this plan.
- Runbook: the machine was shared with other sessions' builds. Every build of this run waited in the
  build-server queue between 7 and 27 minutes for 1 to 2 minutes of build time, and builds were held
  several times for a peer session's native-image runs; `main` moved four times while waiting, three
  of them needing a merge and a further gate run.
- Runbook: a class-level Lombok `@Getter` or `@ToString` turns every new field into API and rendered
  output; neither a local build nor Sonar shows it.
