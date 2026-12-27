# Landing Analysis: PLAN-07 — Ping answers UNKNOWN for a host the JDK client refuses, and two small leftovers

epic: cui-http-3-4-gateway-contract
workstream: WS-01
pr: #346 (https://github.com/cuioss/cui-http/pull/346), merged through the merge queue as `b3707dc299a67cffdf660224c292aeee8f807777`

> Landing record for one shipped plan. Written by the `analyze` verb on 2026-12-27 from the inbox message
> `rb-07-ping-unknown-001.md`, after verifying its claims against git, the CI abstraction, the pull request and
> the merged code. `M/` stands for `cui-http-core/src/main/java/de/cuioss/http/`, `T/` for
> `cui-http-core/src/test/java/de/cuioss/http/`.

## Deliverable Fidelity vs Spec

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1. Ping answers `UNKNOWN` | shipped-as-specified | `M/client/handler/HttpHandler.java:1258-1270`: the catch stands around `requestBuilder()` alone, logs HTTP-118 with the target through `targetForMessage` and returns `UNKNOWN`. `requestBuilder()`, `send`, `sendAsync` and the adapters are not in the diff. Documented in the three documents the spec names. |
| 2. A limit for the blocking test calls | shipped-as-specified | `@Timeout(60)` at class level. The classes under `T/client/` that call a `*Blocking` method and those that carry `@Timeout` are the same seven. |
| 3. The upgrade notes | shipped-as-specified | `doc/upgrade-notes.adoc:34-35` and `:406-408`. |

Git confirms 14 files in `b3707dc` (124 insertions, 9 deletions). One test beyond the spec,
`RedirectPolicyTest.shouldRefuseTargetWithoutAParsedHost`, pins existing behaviour and confirms the hypothesis.

## Three-Layer Analysis

Read in full by the orchestrator, no leaf: the diff is small. By reading only; no build and no test was run here.

- **Verdict:** no blocker, no major, no minor.
- **Public API:** nothing removed or changed in signature. The two pings no longer throw where they threw; that is
  in the upgrade notes.
- **Tests:** the new ping tests assert the return value, the complete text of the record, and that neither the
  password, the user name nor the query key is in any record. That they fail without the fix is the run's
  statement and follows from the code: before the fix nothing in `pingWithMethod` caught the exception.

Info, nothing to do: the overview row of `u34-failure-text` does not list code that catches the exception around a
ping; the section it links to does.

### Spec claims

Claims 0 to 3 corroborated at staging. Claim 4 (a redirect hop cannot raise the same exception) corroborated:
`nextHop` asks `RedirectPolicy.refuse` before `rebuildForHop`, and `refuse` answers a target without a host with
`CROSS_ORIGIN`, also when its name is in the allowlist.

## Metrics and Anomalies

- `inbox landing-check`: `complete: false`, `total_tokens` unknown; `surface_delta` unmeasured.
- `review-gate`: 0 threads, 1 body finding, which the gate lists as undisposed while the run counts it as handled.
  The run is right: the pull request holds its answer, and CodeRabbit withdrew the finding.
- Merge-group run 52029421916 success; Maven Build, CodeQL and Scorecard of the merge commit on `main` green.
- `7616ed7`, the merge of `main`, had no bot review. It brings one line of `pom.xml` (#345). Sourcery did not review.
- Code-scanning alerts read by the orchestrator: 98 and 103 are the only open ones.
- The Sonar figures (0 issues, 0 hotspots, 100 % coverage of new code) are the run's; here only the SonarCloud
  check was seen green.

## Routing and Merge Behavior

One pull request, merge queue, no force-push. Worktree and branch are gone.

## Reconciliation Actions

- Row PLAN-07: `running` to `shipped`, stamped and archived with its spec and the charter WS-01; message archived.
- CodeRabbit asked whether to open an issue for generating the log catalogue. Not taken up: see `epic.md`, Decisions.
- No Open Defect. The release watch has fired.
