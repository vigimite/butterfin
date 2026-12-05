import json
import pathlib
import subprocess
import sys


def run_step(cmd: list[str], cwd: pathlib.Path) -> tuple[bool, str]:
    proc = subprocess.run(
        cmd,
        cwd=cwd,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
    )
    return proc.returncode == 0, proc.stdout.strip()


def main() -> int:
    data = json.load(sys.stdin)
    if (
        data.get("continuationActive")
        or not data.get("fullyIdle", True)
        or data.get("terminationReason") != "NO_TOOL_CALL"
    ):
        print("{}")
        return 0

    cwd = pathlib.Path(data.get("cwd") or ".")
    if not (cwd / "Cargo.toml").exists():
        print("{}")
        return 0

    status_ok, status_out = run_step(["git", "status", "--porcelain"], cwd)
    if not status_ok or not status_out:
        print("{}")
        return 0

    changed_paths = [line[3:].split(" -> ")[-1].strip() for line in status_out.splitlines() if len(line) > 3]
    rust_changed = any(p.endswith(".rs") or p.endswith("Cargo.toml") for p in changed_paths)
    kotlin_changed = any(p.endswith((".kt", ".kts", ".xml")) for p in changed_paths)

    if not rust_changed and not kotlin_changed:
        print("{}")
        return 0

    failures: list[str] = []

    steps: list[tuple[str, list[str]]] = [
        ("style-check", ["python3", "scripts/check-style.py"]),
    ]
    if rust_changed:
        steps.append(("cargo test", ["cargo", "test"]))
        steps.append(("cargo clippy", ["cargo", "clippy", "--all-targets", "--", "-D", "warnings"]))
    if kotlin_changed:
        steps.append(("android lint", ["nix", "develop", "-c", "gradle", "-p", "android", "lintDebug"]))

    for label, cmd in steps:
        ok, out = run_step(cmd, cwd)
        if not ok:
            tail = "\n".join(out.splitlines()[-40:])
            failures.append(f"[{label}]\n{tail}")

    if failures:
        reason = "End-of-turn quality gate failed. Fix these issues before stopping:\n\n" + "\n\n".join(failures)
        print(json.dumps({"decision": "continue", "reason": reason}))
        return 0

    print("{}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
