# AGENTS.md

Guidance for AI coding agents working in this repository. `CLAUDE.md` imports this file and adds the Claude Code
specifics.

## Project

CUI-HTTP is a security-focused HTTP utilities library providing secure validation pipelines, SSL/TLS context management, and HTTP client handlers. The library emphasizes security validation of HTTP components (paths, parameter names and values, headers, content types and cookies). Attack pattern detection (`PatternMatchingStage`) applies to URL paths and parameter names and values, and to header values with one check, a leading script scheme (`javascript:`, `vbscript:`) under `failOnSuspiciousPatterns`; header-name, content-type and cookie validation rely on length, character, allow/block-list and prefix rules, and the header-name lists compare the folded name (`HeaderNameFold`: ASCII lower case, `_` read as `-`). No factory-built body pipeline exists (`PipelineFactory.createPipeline` rejects `ValidationType.BODY`); `DecodingStage`, `CharacterValidationStage` and `LengthValidationStage` can be constructed directly with `ValidationType.BODY` for their decoding, character and body-size checks, and semantic body content validation remains an application-layer responsibility.

- **Language**: Java 21 language level and API for the library `cui-http-core` (`maven.compiler.release` 21 and
  `cui.rewrite.java.level` 21 in `cui-http-core/pom.xml`, main and test code; the second property keeps the
  `pre-commit` profile from moving the module back to Java 25, so change both together), built on JDK 25 or later.
  `cui-http-benchmarking` is not consumed by applications and stays on the Java 25 level of the parent POM.
- **Modules**: `cui-http-core` is the library (artifactId `cui-http`, JPMS `module de.cuioss.http`, defined in
  `cui-http-core/src/main/java/module-info.java`); `cui-http-benchmarking` holds the JMH benchmarks. The root POM is
  `cui-http-parent`.
- **Documentation**: component documentation in `README.adoc` and `doc/client-handlers-readme.adoc`; the security
  architecture in `doc/http-security/specification/specification.adoc`. Which pipeline an attack pattern belongs to is
  decided by the selection matrix in `doc/http-security/specification/pipeline-architecture-standards.adoc`: consult it
  rather than guessing.

## Build

```bash
./mvnw compile                                                 # compile
./mvnw verify -Ppre-commit                                     # quality gate, rewrites files (see Before committing)
./mvnw verify                                                  # full verify
./mvnw verify -Pcoverage                                       # coverage
./mvnw test -pl cui-http-core -am                              # tests of the library
./mvnw verify -Pbenchmark,smoke -pl cui-http-benchmarking -am  # benchmark smoke run
```

The `benchmark` profile sets `skip.benchmark=false`. `smoke` only retunes JMH timings (fewer iterations and warmups,
longer measurement windows), so its run is not measurement-grade, and it runs nothing without `benchmark`.

## Security validation

All validators follow the "Optional return, throws on violation" pattern:

```java
public interface HttpSecurityValidator {
    Optional<String> validate(@Nullable String value) throws UrlSecurityException;
}
```

Validators are thread-safe, composable and fail-secure (they throw `UrlSecurityException` on violations).

- `URLPathValidationPipeline` takes the path component, not an absolute URL: extract the path and pass that.
- `DecodingStage` normalizes Unicode (NFKC for URL paths, NFC for parameter values). `NormalizationStage` resolves
  RFC 3986 dot segments and does no Unicode normalization.
- `CookiePrefixValidationStage` stands alone: it is invoked through `validateCookie(Cookie)`, not as part of a
  factory-built pipeline.
- Security exceptions are built with their builder and carry the failure context. Attack patterns are organized by type
  (CVE, OWASP, protocol-specific).

## Testing

- Minimum 80% line and branch coverage, 100% for critical paths.
- JUnit 5 (`@Test`, `@DisplayName`, `@Nested`), AAA, one logical assertion per test, independent tests.
- Forbidden: Mockito, PowerMock, Hamcrest. Use the CUI alternatives.
- Generate test data with `cui-test-generator`. Test log messages with `@EnableTestLogger` and
  `assertLogMessagePresentContaining`.
- Parameterized tests, in the preferred order: `@GeneratorsSource` (complex objects), `@CompositeTypeGeneratorSource`
  (several related types), `@CsvSource` (simple data), `@ValueSource` (single parameter), `@MethodSource` (last
  resort).
- Tests run on the class path, not the module path.
- Below `cui-http-core/src/test/java/de/cuioss/http/security/`: the attack databases in `database`, the generators in
  `generators`, the database validation tests in `tests`. `database` and `generators` are published as the `generators`
  classifier artifact (`doc/test-generators-readme.adoc`), so a change there reaches consumers.

## Coding standards

- `CuiLogger` as a `private static final LOGGER`, never slf4j or `System.out`.
- JSpecify: `@Nullable` for nullable fields and parameters, `@NonNull` for explicit guarantees. Nullable return values
  use `Optional`. Return empty collections instead of `null`.
- Lombok: `@Builder` for complex objects, `@Value` for immutable objects, `@UtilityClass` for utility classes.
- Never catch generic `Exception`: use specific exception types.
- Fields are final by default, fixed sets are enums, classes are final unless designed for inheritance, collections are
  immutable where possible (`List.of()`, `Set.of()`).
- `cui-http-core` uses Java 21 features (records, sealed classes, switch expressions, text blocks, pattern matching)
  and nothing newer: no unnamed variables (`_`), no API added after Java 21. Consumers such as Apache NiFi 2 run on
  Java 21, and the compiler rejects anything else with `--release 21`.
- A compiler warning fails the build: migrate off the construct instead of suppressing it.

## Documentation

- Javadoc on every public and protected type and method, with parameters, returns, exceptions, `@since` and
  thread-safety notes; all public APIs carry usage examples; every package has a `package-info.java`.
- AsciiDoc: `.adoc` with a header that sets TOC and section numbering, `:source-highlighter: highlight.js`, `xref:` for
  cross-references (not `<<>>`), a blank line before every list, a consistent heading hierarchy.

## Before committing

1. Run the quality gate (`./mvnw verify -Ppre-commit`). It is mandatory and rewrites files in place: `license:format`
   updates license headers and `rewrite:run` applies every configured OpenRewrite recipe, modernization included, so a
   recipe can make semantic source changes.
   - Review every resulting diff and commit it: a run that repaired the tree and a run that changed nothing both exit 0.
   - Fix all errors and warnings.
   - A recipe may add markers: fix them or suppress them with a justification. Never commit a marker.
2. Update the Javadoc and AsciiDoc the change affects.
3. New code has tests, and the existing tests pass.
4. Write a conventional commit message (`feat:`, `fix:`, `chore:`).

## Git Workflow

**Scope**: the manual workflow below applies to ad-hoc changes, those made outside plan-marshall. Work executed through
plan-marshall (`/plan-marshall` plans) is governed by its configuration (`.plan/marshal.json` and the per-plan
execution manifest), including its merge behaviour. A `/land-spec` run (`.claude/skills/land-spec/SKILL.md`), which the
user starts with the spec path to implement one staged orchestrator spec, is plan-marshall work in this sense: it merges
through the merge queue without a manual approval prompt once its gates hold, not under the ad-hoc approval of step 7.

`main` has branch protection and direct pushes are never allowed. Always use this workflow:

1. Create a feature branch: `git checkout -b <branch-name>`
2. Commit changes: `git add <files> && git commit -m "<message>"`
3. Push the branch: `git push -u origin <branch-name>`
4. Create a PR: `gh pr create --repo cuioss/cui-http --head <branch-name> --base main --title "<title>" --body "<body>"`
5. Wait for CI and the bot reviews (CodeRabbit, Sourcery): `gh pr checks --watch`
6. Handle review comments, fetched with `gh api repos/cuioss/cui-http/pulls/<pr-number>/comments`:
   - Clearly valid and fixable: fix it, commit, push, reply with the fix and resolve the comment.
   - Disagree or out of scope: reply with the reason and resolve the comment.
   - Not 100% confident: ask the user before acting.
   - Every comment gets a reply and is resolved.
7. Do not enable auto-merge unless explicitly instructed. Wait for user approval.
8. Return to main: `git checkout main && git pull`

## Releases

Merging a change of `release.current-version` in `.github/project.yml` is a Maven Central release, and a release cannot
be withdrawn. `.github/workflows/release.yml` starts on every merged pull request that touches that file.

- Never change `release.current-version` or `release.next-version` in an ordinary pull request.
- Releases go through the runbook `.claude/skills/release/SKILL.md`.
- Never dispatch the Release workflow outside the runbook: `workflow_dispatch` publishes unconditionally.
- After merging any other change of `.github/project.yml`, check that the release guard skipped the run.

## Temporary Files

Use `.plan/temp/` for all temporary and generated files.
