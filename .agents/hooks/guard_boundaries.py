import json
import re
import sys

GENERATED_SEGMENTS = (
    "/android/app/src/main/jniLibs/",
    "/android/app/src/main/java/uniffi/",
    "/target/",
    "/android/build/",
    "/android/app/build/",
)

PHYSICAL_ADB_PATTERN = re.compile(
    r"\badb\b.*(?:\._adb-tls-connect\._tcp|-s\s+(?:192\.168\.|10\.|172\.(?:1[6-9]|2\d|3[01])\.))"
)
GIT_COMMIT_PATTERN = re.compile(r"\bgit\s+commit\b")


def respond(decision: str, reason: str | None = None) -> None:
    payload: dict[str, str] = {"decision": decision}
    if reason:
        payload["reason"] = reason
    print(json.dumps(payload))


def main() -> int:
    data = json.load(sys.stdin)
    tool_call = data.get("toolCall", {})
    name = tool_call.get("name", "")
    args = tool_call.get("args", {})

    if name in ("write_file", "edit_file"):
        path = str(args.get("Path", "")).replace("\\", "/")
        for segment in GENERATED_SEGMENTS:
            if segment in path:
                respond(
                    "deny",
                    f"AGENTS.md boundary: do not edit generated outputs ({segment.strip('/')}).",
                )
                return 0
        respond("allow")
        return 0

    if name == "run_command":
        cmd = str(args.get("CommandLine", ""))
        if PHYSICAL_ADB_PATTERN.search(cmd):
            respond(
                "deny",
                "AGENTS.md boundary: do not touch physical/mDNS ADB devices unless explicitly asked.",
            )
            return 0
        if GIT_COMMIT_PATTERN.search(cmd):
            respond(
                "force_ask",
                "AGENTS.md boundary: commits require explicit user confirmation.",
            )
            return 0
        if args.get("BypassSandbox"):
            respond("ask")
            return 0
        respond("allow")
        return 0

    respond("ask")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
