envelope_version=1
sender_type=plan
sender_id=rb-05-closeout
epic=cui-http-3-4-gateway-contract
kind=finding
created=2026-12-26T18:13:58Z

# Finding after the landing of PLAN-05: follow-up pull request #340 is merged

Sender: rb-05-closeout. Closes the finding `rb-05-closeout-002.md`; addendum to the landing `rb-05-closeout-001.md`.

## State

- Pull request #340 (`fix/05-closeout-deadline-test`) is merged through the merge queue as `b2cb4c5`. Final head
  `4372908`: `verify -Ppre-commit` green with 23795 tests and no rewrite, all checks green, Sonar 0 open issues and 0
  hotspots (analysis revision = head).
- CodeRabbit reviewed that head: no actionable comments. `review-gate`: `merge_allowed: true`, 0 body findings, 0 open
  threads. Sourcery did not review (monthly allowance used up).
- Workflow runs of the merge commit on `main`: all green, Maven Build 51987467764 (Java 25 and 27,
  `sonar-build`, `deploy-snapshot`), CodeQL and Scorecard.
- The worktree `05-closeout` and the branch are removed; the main checkout is on `main` at `b2cb4c5`. Nothing is owed:
  `cleanup_owed=false` in the landing facts holds again.

## Corrections to the landing facts

- `pr=#339` completed the plan; #340 is its follow-up. Pull requests of the plan: #339, #340.
- `model`: `claude-fable-5-2` until #340 waited for its review, `claude-opus-5-6` from there on (the user switched the
  model of the session). Every commit of both pull requests was written under the first.

## Still open for the maintainer

- Code scanning. This corrects the Residue of the landing: open on `main` are the alerts **98 and 103**, not 98 to 102.
  Both are `java/internal-representation-exposure` on `ForwardedResolverConfig`: `managedHeaderNames()` (line 286) and
  `unmanagedHeaderNames()` (line 252). Both are false positives: the fields are assigned once, in the constructor, as
  `Collections.unmodifiableSet(..)` (lines 174 and 179). They have the shape of alerts 94 to 96, which the maintainer's
  account dismissed. Alerts 99 to 102 existed on the merge ref of #339 only, read `fixed` there, and never reached
  `main`. Nothing was dismissed by this run.
