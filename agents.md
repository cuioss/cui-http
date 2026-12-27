# AGENTS.md

This file provides guidance to AI coding agents when working with the CUI-HTTP project.

## Project Overview

CUI-HTTP is a security-focused HTTP utilities library providing secure validation pipelines, SSL/TLS context management, and HTTP client handlers. The library emphasizes security validation of HTTP components (paths, parameter names and values, headers, content types and cookies). Attack pattern detection (`PatternMatchingStage`) applies to URL paths and parameter names and values, and to header values with one check, a leading script scheme (`javascript:`, `vbscript:`) under `failOnSuspiciousPatterns`; header-name, content-type and cookie validation rely on length, character, allow/block-list and prefix rules, and the header-name lists compare the folded name (`HeaderNameFold`: ASCII lower case, `_` read as `-`). No factory-built body pipeline exists (`PipelineFactory.createPipeline` rejects `ValidationType.BODY`); `DecodingStage`, `CharacterValidationStage` and `LengthValidationStage` can be constructed directly with `ValidationType.BODY` for their decoding, character and body-size checks, and semantic body content validation remains an application-layer responsibility.

- **Language**: Java 21 language level and API for the library `cui-http-core` (`maven.compiler.release` 21 and `cui.rewrite.java.level` 21 in `cui-http-core/pom.xml`, main and test code; the second property keeps the `pre-commit` profile from moving the module back to Java 25, so change both together), built on JDK 25 or later; JPMS module system (`module de.cuioss.http`). `cui-http-benchmarking` is not consumed by applications and stays on the Java 25 level of the parent POM
- **Build System**: Maven — invoked via the canonical build-executor commands documented in `CLAUDE.md` (Build Commands), for example `python3 .plan/execute-script.py plan-marshall:build-maven:maven run --command-args "verify"`. Do not hard-code `./mvnw` or `mvn` while that executor is available; without plan-marshall, use the `./mvnw` equivalents listed in the same section.
- **Testing**: JUnit 5 (no Mockito, PowerMock, or Hamcrest)
- **Code Quality**: SonarCloud integration with a mandatory pre-commit run (auto-fixes: it rewrites files in place)

## Dev Environment Tips

### Build and Run Commands

Invoke all builds via the canonical build-executor commands documented in the "Build Commands"
section of `CLAUDE.md` (compile, quality gate / pre-commit, full verify, coverage, and the
module-scoped test and benchmark commands). Each has the form
`python3 .plan/execute-script.py plan-marshall:build-maven:maven run --command-args "<args>"`, and
while that executor is present, do not hard-code build tool commands (`./mvnw`, `mvn`).

`.plan/execute-script.py` is generated per machine by plan-marshall and is gitignored. In an
environment without plan-marshall it does not exist; there, run `./mvnw <args>` with the same
argument string — `CLAUDE.md` lists the `./mvnw` equivalent of every executor command.

### Architecture, Pipeline Selection, and Test Organization

The component architecture (security validation pipelines, validation stages, client handlers),
the pipeline-selection rules, and the test organization are maintained as the single source of
truth in `CLAUDE.md` (see its "Architecture" and "Testing Architecture" sections). Refer there
to avoid drift; they are intentionally not duplicated here.

### Key Dependencies and Modules

- **cui-java-tools**: Core utilities and CuiLogger
- **JSpecify**: Null-safety annotations (`@Nullable`, `@NonNull`)
- **Lombok**: Code generation (`@Builder`, `@Value`, `@UtilityClass`)
- **JUnit 5**: Testing framework (test scope)
- **cui-test-generator**: Test data generation (test scope)

## Testing Instructions

### Test Execution

Run tests via the canonical build-executor commands in the "Build Commands" section of
`CLAUDE.md` (the module-scoped test command and the coverage command). Do not hard-code
`./mvnw`/`mvn` while the executor is available; without plan-marshall, run the `./mvnw`
equivalents listed there (`./mvnw test -pl cui-http-core -am`, `./mvnw verify -Pcoverage`).

### Test Requirements

- **Minimum 80% line and branch coverage** (100% for critical paths)
- Use JUnit 5 (`@Test`, `@DisplayName`, `@Nested`)
- Follow AAA pattern (Arrange-Act-Assert)
- One logical assertion per test
- Tests must be independent
- Use cui-test-generator for test data generation
- Use `@EnableTestLogger` for testing log messages
- Use `assertLogMessagePresentContaining` for log validation
- **Forbidden**: Mockito, PowerMock, Hamcrest - use CUI alternatives

### Parameterized Tests

Annotation hierarchy (preferred order):
1. `@GeneratorsSource` - Most preferred for complex objects
2. `@CompositeTypeGeneratorSource` - For multiple related types
3. `@CsvSource` - Standard choice for simple data
4. `@ValueSource` - Single parameter variations
5. `@MethodSource` - Last resort only

## Coding Standards

### Core Requirements

- **Use CuiLogger**: Private static final LOGGER (never slf4j or System.out)
- **JSpecify Null-Safety**: Use `@Nullable` for nullable fields/parameters (nullable return values use `Optional`, below); `@NonNull` for explicit non-null guarantees
- **Lombok Annotations**: `@Builder` for complex objects, `@Value` for immutable objects, `@UtilityClass` for utility classes
- **Return empty collections** instead of null
- **Use Optional** for nullable return values
- **Never catch generic Exception** - always use specific exception types
- **Make fields final** by default
- **Use enum** instead of constants for fixed sets

### Java Standards

- Use Java 21 features (records, switch expressions, text blocks, pattern matching) in `cui-http-core`. Nothing newer: no unnamed variables (`_`), no API added after Java 21. Consumers such as Apache NiFi 2 run on Java 21, and the compiler rejects anything else with `--release 21`
- Use sealed classes for restricted hierarchies
- Stream API for complex data transformations
- Method references over lambdas when possible
- Prefer composition over inheritance
- Mark classes final unless designed for inheritance
- Prefer immutable collections (`List.of()`, `Set.of()`)

### Security Validation Contract

All validators follow this pattern:

```java
public interface HttpSecurityValidator {
    Optional<String> validate(@Nullable String value) throws UrlSecurityException;
}
```

Validators are thread-safe, composable, and fail-secure (throw `UrlSecurityException` on violations).

## Documentation Standards

### Javadoc Requirements

- Every public and protected class/interface must be documented
- Document all public methods with parameters, returns, and exceptions
- Include `@since` tag with version information
- Document thread-safety considerations
- Include usage examples for complex classes and methods
- Every package must have `package-info.java`
- Use `{@link}` for references to classes, methods, and fields

### AsciiDoc Standards

- Use `.adoc` extension
- Include proper document header with TOC and section numbering
- Use `:source-highlighter: highlight.js` attribute
- Use `xref:` syntax for cross-references (not `<<>>`)
- Blank lines required before all lists
- Consistent heading hierarchy

## PR Instructions

### Before Committing

1. **Run the pre-commit auto-fix** (MANDATORY): run the quality-gate command from the "Build Commands"
   section of `CLAUDE.md` (the canonical `verify -Ppre-commit` build-executor invocation; do not
   hard-code `./mvnw`/`mvn` while the executor is available — without plan-marshall, run
   `./mvnw verify -Ppre-commit`).
   - This REWRITES your files in place: `license:format` updates license headers and
     `rewrite:run` applies every configured OpenRewrite recipe -- modernization, not only
     formatting, so a recipe can make semantic source changes. Review every resulting diff
     and commit it - a run that repaired the tree and a run that changed nothing both exit 0.
   - Fix ALL errors and warnings
   - Address code quality, formatting, and linting issues
   - Some recipes may add markers - fix them or suppress with justification
   - Never commit markers

2. **Update Documentation**:
   - Update Javadoc for public APIs
   - Update AsciiDoc documentation if necessary

3. **Test Coverage**:
   - New code requires appropriate test coverage
   - Existing tests must continue to pass

4. **Commit Message**: Follow Git Commit Standards

### Important Files

- `/doc/http-security/specification/pipeline-architecture-standards.adoc`: Pipeline selection rules
- `/doc/http-security/specification/specification.adoc`: Security architecture specification
- `/cui-http-core/src/main/java/module-info.java`: Module definition

## Development Notes

- Use `.plan/temp/` for ALL temporary files (covered by `Write(.plan/**)` permission - avoids permission prompts)
- The project uses Java modules (JPMS) - main code in `module de.cuioss.http`
- Tests run on classpath (not module path) to bypass JPMS restrictions
- All public APIs must have Javadoc with usage examples
- Security exceptions use builder pattern with detailed failure context
- Attack patterns are organized by type (CVE, OWASP, protocol-specific)

## Test Generators Artifact

The project produces a separate `generators` artifact containing security testing utilities for
reuse in other projects. See the "Test Generators" section of `CLAUDE.md` for the Maven
coordinates.
