#!/usr/bin/env python3
"""Check once, at the pinned SHA, that the web dev server starts. Publishes nothing.

  build_web.py <sha> [--log FILE] [--timeout SECONDS] [--base REF] [--port 3000]

Installs dependencies, asks Nx which marketplace apps the change affects (against `--base`),
starts only those with `setup_web.py`, then stops them. With none affected it starts nothing and
passes. Prints the Build result JSON; exits 1 when blocked. Standard library only.
"""

import argparse
import json
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import setup_web  # noqa: E402

CHECK_SECONDS = 600
BUILD_LOG = "/tmp/build.log"  # nosec B108 - a log file, never read back


def result(
    sha, status="passed", projects=(), reason=None, cause=None, repairs=(), **details
):
    return {
        "stage": "build",
        "status": status,
        "sha": sha,
        "projects": list(projects),
        "blocked_reason": reason,
        "cause": cause,
        "repairs": list(repairs),
        **details,
    }


def check(args):
    started = time.time()
    log = Path(args.log)
    failed = setup_web.install_dependencies(log, attempts=2)
    if failed:
        cause, reason = failed
        return result(args.sha, "blocked", reason=reason, cause=cause)
    try:
        affected = setup_web.affected_apps(args.base)
    except setup_web.Blocked as error:
        return result(
            args.sha,
            "blocked",
            reason=str(error),
            cause=setup_web.UNKNOWN,
            checked_seconds=int(time.time() - started),
        )
    if not affected:
        return result(
            args.sha,
            affected=[],
            note="No marketplace app is affected, so no server was started.",
            checked_seconds=int(time.time() - started),
        )
    start_args = setup_web.build_parser().parse_args(
        [
            "start",
            "--apps",
            ",".join(affected),
            "--log",
            str(log.with_name("dev-check.server.log")),
            "--timeout",
            str(args.timeout),
            "--base",
            args.base,
            "--port",
            str(args.port),
        ]
    )
    outcome = setup_web.start(start_args)
    seconds = int(time.time() - started)
    if outcome["ready"]:
        setup_web.stop_group(outcome["pid"])
        return result(
            args.sha,
            projects=outcome["projects"],
            affected=affected,
            repairs=outcome["repairs"],
            warmed=outcome.get("warmed", {}),
            checked_seconds=seconds,
        )
    details = {key: outcome[key] for key in ("files", "excerpt") if key in outcome}
    return result(
        args.sha,
        "blocked",
        reason=outcome["reason"],
        cause=outcome["cause"],
        repairs=outcome["repairs"],
        checked_seconds=seconds,
        **details,
    )


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("sha")
    parser.add_argument("--log", default=BUILD_LOG)
    parser.add_argument("--timeout", type=int, default=CHECK_SECONDS)
    parser.add_argument("--base", default=setup_web.DEFAULT_BASE)
    parser.add_argument("--port", type=int, default=3000)
    outcome = check(parser.parse_args(argv))
    print(json.dumps(outcome))
    sys.exit(0 if outcome["status"] == "passed" else 1)


if __name__ == "__main__":
    main()
