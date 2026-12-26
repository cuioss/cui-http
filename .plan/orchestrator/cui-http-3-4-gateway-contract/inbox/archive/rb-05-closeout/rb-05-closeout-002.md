envelope_version=1
sender_type=plan
sender_id=rb-05-closeout
epic=cui-http-3-4-gateway-contract
kind=finding
created=2026-12-26T15:39:55Z

# Finding after the landing of PLAN-05: one unstable test on `main`, follow-up pull request #340

Sender: rb-05-closeout. Addendum to the landing `rb-05-closeout-001.md` (pull request #339, merge commit `365bc92`).

## What happened

The Maven Build run of the merge commit on `main` (run 51966727331) failed once in the job `sonar-build`:
`HttpAdapterCancellationTest.deadlineOnDerivedStageEndsTheRequest[2]`, "the call is cancelled ==> expected: <true> but
was: <false>". `build (25)`, `build (27)` and CodeQL of the same commit were green, and `deploy-snapshot` was skipped.
Started again once, the run is green and the snapshot is deployed with it.

## Cause

A race in the test, not in the library. When a deadline passes on a derived stage, the timer thread cancels the stage
first, which hands the timeout to the bounded future, and cancels the call after it; that is the order the Javadoc of
`HttpAdapter` states for `cancel(true)` on a derived stage. The test read `call.isCancelled()` as soon as it had the
timeout result. A probe on JDK classes showed the early read in 150 of 3000 runs. The order was the same before
PLAN-05; deliverable 1 (a cancelled stage no longer cancels the call a second time) made the window wider, so the
failure is counted as caused by the plan.

## Follow-up

Pull request #340 (`fix/05-closeout-deadline-test`): the two tests that read the state at once
(`HttpAdapterCancellationTest.deadlineOnDerivedStageEndsTheRequest`,
`HttpAdapterDeadlineContractTest.deadlineOnDerivedStageCancelsTheCall`) wait for the call to end with a cancellation;
the Javadoc of `withDeadline` states the order for a derived stage; the first test starts its deadline once the server
has sent its headers. No behaviour changes. At its head `4372908`: quality gate green (23795 tests, no rewrite), checks
green, Sonar 0 open. It waits for its required CodeRabbit review: the account's limit of one review an hour is shared
with three other sessions, and its turn is about 17:58Z on 2026-12-26.

## For the landing facts

`pr=#339` stays the pull request that completed the plan. Until #340 is merged, `cleanup_owed` is in fact true: the
worktree `05-closeout` and the branch `fix/05-closeout-deadline-test` exist again.
