#!/usr/bin/env python3
"""Benchmark CI pipeline helper for GitHub Pages deployment.

Manages benchmark history and assembles deployment artifacts for cuioss.github.io.

Subcommands:
    prepare-history  Copy fetched history into the module results for Maven trend calculation.
    assemble         Merge history, enforce retention, and combine artifacts for deployment.

Usage in CI:
    # Before Maven benchmark runs:
    python3 cui-http-benchmarking/scripts/benchmark-pages.py prepare-history \
        --previous-pages-dir previous-pages/cui-http/benchmarks \
        --micro-results cui-http-benchmarking/target/benchmark-results/gh-pages-ready

    # After Maven benchmark runs:
    python3 cui-http-benchmarking/scripts/benchmark-pages.py assemble \
        --micro-results cui-http-benchmarking/target/benchmark-results/gh-pages-ready \
        --previous-pages-dir previous-pages/cui-http/benchmarks \
        --output-dir gh-pages \
        --commit-sha "$COMMIT_SHA"
"""

import argparse
import json
import re
import shutil
import sys
from datetime import datetime, timezone
from pathlib import Path

# Badge files produced by micro benchmarks and their names in the root badges/ directory.
_BADGE_MAPPING = {
    "micro": {
        "performance-badge.json": "performance-badge.json",
        "trend-badge.json": "trend-badge.json",
        "last-run-badge.json": "last-run-badge.json",
    },
}

_DEFAULT_MAX_HISTORY = 10

# Current-run artifacts that a gh-pages-ready directory must contain before it may be assembled
# and deployed. Paths are relative to the module's gh-pages-ready directory.
#
# A gh-pages-ready directory that merely EXISTS is not evidence that this run produced benchmark
# data: a previous run's badges, or a directory materialized as a side effect, satisfy a bare
# is_dir() check while carrying no current-run results. Deploying that tree replaces the published
# benchmarks with incomplete data. These three files are the load-bearing outputs of the report
# generator, so requiring all three (non-empty) makes the partial-directory case fail here rather
# than at deploy time:
#   data/original-jmh-result.json  raw JMH result for this run - the actual measurement payload
#   data/benchmark-data.json       processed report data consumed by data-loader.js
#   index.html                     report entry point served from GitHub Pages
#
# These names are produced by the out-of-repo de.cuioss.sheriff.oauth:benchmarking-common report
# generator, not by anything in this repository, and were confirmed against a real benchmark run's
# output tree. If that dependency is upgraded and renames an output, this gate fails loudly with
# the missing path named - update this tuple to match the new output rather than removing the gate.
_REQUIRED_RESULT_ARTIFACTS = (
    "data/original-jmh-result.json",
    "data/benchmark-data.json",
    "index.html",
)

# Trend history deployed before this cutoff was recorded while the forwarded attack benchmark
# measured the JUL ConsoleHandler instead of the resolver, so those numbers are not comparable
# with post-fix runs. Previously deployed entries whose timestamp prefix sorts before this value
# are purged instead of being merged forward. Shape matches the timestamp prefix of a
# {timestamp}-{sha8}.json history entry: yyyy-MM-dd-THHmmZ.
_HISTORY_PURGE_BEFORE = "2026-08-29-T0000Z"

# Exact shape of a deployed history entry: {yyyy-MM-dd-THHmmZ}-{sha8}.json. Matching the whole
# name — not just splitting on the last hyphen — is what makes the cutoff comparison fail-closed:
# a name like "zz-bad.json" sorts after the cutoff string but is not a history entry at all.
_HISTORY_ENTRY_PATTERN = re.compile(
    r"(?P<timestamp>\d{4}-\d{2}-\d{2}-T\d{4}Z)-(?P<sha8>[0-9a-fA-F]{8})\.json"
)


def _is_post_cutoff(filename: str) -> bool:
    """Report whether a history entry was recorded at or after the purge cutoff.

    The comparison is lexicographic over the timestamp prefix of a ``{timestamp}-{sha8}.json``
    file name — no JSON is parsed. Fail-closed: a name that does not match that exact shape is
    treated as pre-cutoff and therefore purged, so a malformed entry can never be merged
    forward on the strength of sorting after the cutoff string.

    Args:
        filename: History file name, e.g. ``2026-08-29-T1200Z-a1b2c3d4.json``.

    Returns:
        True when the entry should be merged forward, False when it should be purged.
    """
    match = _HISTORY_ENTRY_PATTERN.fullmatch(filename)
    if match is None:
        return False
    return match.group("timestamp") >= _HISTORY_PURGE_BEFORE


def _copy_json_files(
    src_dir: Path,
    dst_dir: Path,
    *,
    skip_existing: bool = False,
) -> tuple[int, int]:
    """Copy post-cutoff .json files from src to dst, purging older entries.

    Args:
        src_dir: Source directory scanned for ``*.json`` entries.
        dst_dir: Destination directory, created when missing.
        skip_existing: When True, an already-present destination file is left untouched.

    Returns:
        ``(copied, purged)`` — the number of files copied and the number dropped by the
        :func:`_is_post_cutoff` predicate.
    """
    dst_dir.mkdir(parents=True, exist_ok=True)
    copied = 0
    purged = 0
    for f in src_dir.glob("*.json"):
        if not _is_post_cutoff(f.name):
            purged += 1
            continue
        dst = dst_dir / f.name
        if skip_existing and dst.exists():
            continue
        shutil.copy2(f, dst)
        copied += 1
    return copied, purged


def _enforce_retention(history_dir: Path, max_files: int) -> int:
    """Keep only the newest max_files JSON files (sorted by name descending). Returns count removed."""
    if not history_dir.is_dir():
        return 0
    files = sorted(history_dir.glob("*.json"), reverse=True)
    removed = 0
    for old_file in files[max_files:]:
        old_file.unlink()
        removed += 1
    return removed


def prepare_history(args: argparse.Namespace) -> None:
    """Copy previously deployed history files to where Maven reads and archives history.

    That is HistoricalDataManager's default, <results>/history. The trend badge is calculated
    from that directory only, so without the previous entries it compares a run with itself. The
    target directory must survive until the benchmark run: a Maven clean in between discards it.
    """
    previous_dir = Path(args.previous_pages_dir)

    if not previous_dir.is_dir():
        print(f"No previous pages directory found at {previous_dir}, skipping history preparation")
        return

    history_src = previous_dir / "micro" / "history"
    if not history_src.is_dir():
        print(f"No previous history found at {history_src}, starting a new one")
        return
    count, purged = _copy_json_files(history_src, Path(args.micro_results) / "history")
    print(f"Prepared {count} micro history files")
    if purged:
        print(f"Purged {purged} micro history entries recorded before {_HISTORY_PURGE_BEFORE}")


def assemble(args: argparse.Namespace) -> None:
    """Merge history, enforce retention, and combine artifacts for deployment.

    Note: History archiving (current run -> history/) is handled by Maven's
    HistoricalDataManager.archiveCurrentRun() during the benchmark verify phase.
    This function only merges previously deployed history and enforces retention.
    """
    now = datetime.now(timezone.utc)
    output_dir = Path(args.output_dir)
    previous_dir = Path(args.previous_pages_dir) if args.previous_pages_dir else None
    commit_sha = args.commit_sha
    max_history = args.max_history

    # Collect configured benchmark modules
    modules: list[tuple[str, Path]] = []
    if args.micro_results:
        modules.append(("micro", Path(args.micro_results)))

    if not modules:
        print("Error: --micro-results is required", file=sys.stderr)
        sys.exit(1)

    # 0. Require every configured module's results directory to exist, before any
    # directory-creating work runs. The step-1 history merge below calls mkdir(parents=True) on
    # {results_dir}/history, which would materialize a missing results directory and mask the
    # absence from any later check. A missing results directory means the benchmark run produced
    # no artifacts for that module, so there is nothing legitimate to deploy: fail here rather
    # than assembling — and publishing — a silently incomplete tree.
    for name, results_dir in modules:
        if not results_dir.is_dir():
            print(f"Error: {name} results not found at {results_dir}", file=sys.stderr)
            sys.exit(1)
        # A present-but-partial results directory is the residual gap the is_dir() check above
        # cannot see: a gh-pages-ready directory holding stale badges but no current-run JMH
        # result still assembles, and the deploy step then publishes incomplete benchmark data
        # over the previous complete tree. Require every current-run artifact, non-empty.
        for relative_path in _REQUIRED_RESULT_ARTIFACTS:
            artifact = results_dir / relative_path
            if not artifact.is_file():
                print(
                    f"Error: {name} results at {results_dir} are incomplete - "
                    f"missing {relative_path}",
                    file=sys.stderr,
                )
                sys.exit(1)
            if artifact.stat().st_size == 0:
                print(
                    f"Error: {name} results at {results_dir} are incomplete - "
                    f"{relative_path} is empty",
                    file=sys.stderr,
                )
                sys.exit(1)

    # 1. Merge previous history (skip files that already exist to avoid overwriting current run)
    if previous_dir and previous_dir.is_dir():
        for name, results_dir in modules:
            prev_history = previous_dir / name / "history"
            if not prev_history.is_dir():
                continue
            history_dir = results_dir / "history"
            count, purged = _copy_json_files(prev_history, history_dir, skip_existing=True)
            print(f"Merged {count} previous {name} history files")
            if purged:
                print(
                    f"Purged {purged} previous {name} history entries recorded "
                    f"before {_HISTORY_PURGE_BEFORE}"
                )

    # 2. Enforce retention policy per module
    for name, results_dir in modules:
        removed = _enforce_retention(results_dir / "history", max_history)
        if removed:
            print(f"Removed {removed} old {name} history files (retention: {max_history})")

    # 3. Combine into output directory
    output_dir.mkdir(parents=True, exist_ok=True)
    badges_dir = output_dir / "badges"
    badges_dir.mkdir(exist_ok=True)

    for name, results_dir in modules:
        # Copy full module output into type subdirectory
        shutil.copytree(results_dir, output_dir / name, dirs_exist_ok=True)
        print(f"Copied {name} benchmark artifacts to {output_dir / name}")

        # Promote badges to root badges/ directory with mapped names
        module_badges = results_dir / "badges"
        if module_badges.is_dir() and name in _BADGE_MAPPING:
            for src_name, dst_name in _BADGE_MAPPING[name].items():
                src = module_badges / src_name
                if src.is_file():
                    shutil.copy2(src, badges_dir / dst_name)

    # 4. Write deployment metadata
    metadata = {
        "timestamp": now.strftime("%Y-%m-%dT%H:%M:%SZ"),
        "commit": commit_sha,
    }
    (output_dir / "metadata.json").write_text(json.dumps(metadata, indent=2) + "\n")

    # Summary
    print(f"\nAssembled deployment artifacts in {output_dir}/")
    for entry in sorted(output_dir.iterdir()):
        print(f"  {entry.name}/ " if entry.is_dir() else f"  {entry.name}")


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Benchmark CI pipeline helper for GitHub Pages deployment.",
    )
    subparsers = parser.add_subparsers(dest="command", required=True)

    # prepare-history
    prep = subparsers.add_parser(
        "prepare-history",
        help="Copy fetched history into the module results for Maven trend calculation.",
    )
    prep.add_argument(
        "--previous-pages-dir", required=True,
        help="Path to previously deployed pages (e.g. previous-pages/cui-http/benchmarks)",
    )
    prep.add_argument(
        "--micro-results", required=True,
        help="Path to micro benchmark gh-pages-ready directory",
    )

    # assemble
    asm = subparsers.add_parser(
        "assemble",
        help="Merge history, enforce retention, and combine all benchmark artifacts for deployment.",
    )
    asm.add_argument(
        "--micro-results",
        help="Path to micro benchmark gh-pages-ready directory",
    )
    asm.add_argument(
        "--previous-pages-dir",
        help="Path to previously deployed pages for history merging",
    )
    asm.add_argument(
        "--output-dir", required=True,
        help="Output directory for combined deployment artifacts",
    )
    asm.add_argument(
        "--commit-sha", required=True,
        help="Git commit SHA recorded in the deployment metadata.json (metadata only; "
             "history archive naming is handled Maven-side by HistoricalDataManager)",
    )
    asm.add_argument(
        "--max-history", type=int, default=_DEFAULT_MAX_HISTORY,
        help=f"Maximum number of history entries to retain (default: {_DEFAULT_MAX_HISTORY})",
    )

    args = parser.parse_args()

    command_handlers = {
        "prepare-history": prepare_history,
        "assemble": assemble,
    }
    command_handlers[args.command](args)


if __name__ == "__main__":
    main()
