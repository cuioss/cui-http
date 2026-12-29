# CLAUDE.md

@AGENTS.md

Claude Code specifics, in addition to the shared guidance above.

- The release runbook is the project skill `/release` (`.claude/skills/release/SKILL.md`). Use it for every release; do
  not improvise the steps.
- `/land-spec <spec> effort=<level>` (`.claude/skills/land-spec/SKILL.md`) implements one staged orchestrator spec in a
  single session and lands it; started by the user only.

## Build Commands

`AGENTS.md` writes `./mvnw <args>` for every reader. While `.plan/execute-script.py` exists, do not run `./mvnw` or
`mvn`: pass those arguments to the canonical build executor.

- Compile: `python3 .plan/execute-script.py plan-marshall:build-maven:maven run --command-args "compile"`
- Quality gate: `python3 .plan/execute-script.py plan-marshall:build-maven:maven run --command-args "verify -Ppre-commit"`
- Full verify: `python3 .plan/execute-script.py plan-marshall:build-maven:maven run --command-args "verify"`
- Coverage: `python3 .plan/execute-script.py plan-marshall:build-maven:maven run --command-args "verify -Pcoverage"`
- Tests (cui-http): `python3 .plan/execute-script.py plan-marshall:build-maven:maven run --command-args "test -pl cui-http-core -am"`
- Benchmark (cui-http-benchmarking): `python3 .plan/execute-script.py plan-marshall:build-maven:maven run --command-args "verify -Pbenchmark,smoke -pl cui-http-benchmarking -am"`

The executor is generated per machine by plan-marshall and is gitignored. Without it, run `./mvnw` with the same
arguments.

Use a Bash timeout of 600000 ms for builds, and analyze each build's TOON result (`status`,
`errors[N]{file,line,message,category}`, `log_file`).

## Tool Usage

- Use Read, Edit and Write instead of shell commands (`cat`, `echo`).
- Search with the Glob and Grep tools where the session has them, otherwise `find` and `grep` through Bash.
