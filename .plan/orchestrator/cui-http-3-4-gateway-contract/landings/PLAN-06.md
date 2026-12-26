# Landing Analysis: PLAN-06 — Final cleanup for 3.4: test races in the client tests and the open points of the closeout

epic: cui-http-3-4-gateway-contract
workstream: WS-01
pr: #342 (https://github.com/cuioss/cui-http/pull/342), merged through the merge queue as `872dcec9a52ea13289267a12425fff707ab0491a`

> Landing record for one shipped plan. Written by the `analyze` verb on 2026-12-26 from the inbox message
> `rb-06-final-cleanup-001.md`, after verifying its claims against git, the CI abstraction, the pull request
> body and the merged code. `M/` stands for `cui-http-core/src/main/java/de/cuioss/http/`, `T/` for
> `cui-http-core/src/test/java/de/cuioss/http/`.

## Deliverable Fidelity vs Spec

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1. Test races C3 to C21 | shipped-as-specified | All 19 repaired or stated (C9; one dispatcher of C18), one row each in the pull request. Test code only. |
| 2. The target in a message | shipped, wider | (a) to (d) met: `M/client/handler/HttpHandler.java:1136-1144`, `:1162-1168`, `:955-965`, `:979-983`. Beyond the spec, same pattern: `requestBuilder()`, the `IllegalStateException` for a URI that is no URL, `toString()` of the builder. |
| 3. The strip recipe | shipped-as-specified | Class Javadocs of `ForwardedHeaderResolver` and `ForwardedHeaderFamily`; zero-width characters documented as not replaced. |
| 4. Residue | shipped-as-specified | Full `verify` green, three suite runs green (77.7, 73.2, 74.5 s against 71.8 s before), alerts 98 and 103 named for dismissal. |

Git confirms 33 files in `872dcec` (1756 insertions, 754 deletions). The run implemented the re-cut spec of the
ledger worktree (`3550280`), not the older text on `main`.

## Three-Layer Analysis

Read by one read-only leaf (`execution-context-level-3`), by reading only; no build and no test was run here. The
orchestrator read the whole production and documentation diff and re-read P1 to P3 below.

- **Verdict:** no blocker, no major, two minors, the rest info.
- **Public API:** nothing removed or changed in signature or exception type. New: the builder's `toString()`.

| # | Severity | Where | What |
|---|----------|-------|------|
| P1 | minor, older than 3.4 | `M/client/handler/HttpHandler.java:1250-1275` | `pingHead()` and `pingGet()` promise `UNKNOWN` "if an error occurred". For a host the JDK client refuses (`http://my_host/`), `requestBuilder()` throws `IllegalArgumentException`, which `pingWithMethod` does not catch. Leaks nothing. |
| P2 | minor | `T/client/adapter/` | 67 `*Blocking()` calls in five test classes wait on `future.get()` without a limit. A regression would hang the build instead of failing it. No flake in a correct build. |
| P3 | info | `doc/upgrade-notes.adoc:34-35` | The table says the complete text is on `getCause()`, a `Location` or URL string excepted. The `Unsupported URI` failure is a further exception; the section below the table is right. |

Info, nothing to do: 3 s limits in `HttpAdapterDeadlineTest` and two cancellation tests that only a stalled machine
exceeds; three assertions that can hardly fail beside sound ones; the abandoned-retry tests can miss a regression
if the JDK changes the order of delayed tasks; ambiguous targets (`https://user:1234/x@host`, `https://token/x@host`,
`user:password@host`) stay as they are and are documented.

### Spec claims

Claims 0 to 6 and 8 to 10 corroborated. Claim 7 contradicted in one half: a `Location` with a leading blank does
not reach the handler over HTTP/2, the JDK client trims it; the U+00A0 half holds. No rescope: the rule is kept.

## Metrics and Anomalies

- `inbox landing-check`: `complete: false`, `total_tokens` unknown; `surface_delta` unmeasured.
- `review-gate`: 0 threads, 1 body finding, which the gate lists as undisposed; the run states it fixed in `22455da`.
- Merge-group run 52008837316 success; Maven Build, CodeQL and Scorecard of the merge commit on `main` green.
- `22455da` and `184f959` had no full bot review. Sourcery did not review.
- Code-scanning alerts read by the orchestrator: 98 and 103 are the only open ones.

## Routing and Merge Behavior

One pull request, merge queue, no force-push. The runbook lessons of the run are on `main` with pull request #343.

## Reconciliation Actions

- Row PLAN-06: `running` to `shipped`, stamped and archived with its spec; message archived.
- P1, P2 and P3 are Open Defects of `epic.md`; the dismissal of alerts 98 and 103 is a Watch.
