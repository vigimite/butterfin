import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
RUST_ROOT = ROOT / "crates" / "butterfin-core" / "src"
KOTLIN_ROOT = ROOT / "android" / "app" / "src" / "main" / "java" / "dev" / "butterfin" / "app"
TV_GLOW_DIRS = (
    KOTLIN_ROOT / "ui" / "tv",
    KOTLIN_ROOT / "ui" / "player",
)
TV_GLOW_CALL = re.compile(r"\b(?:Card|Button|TvButton|Surface)\s*\(")
RAW_STRING_START = re.compile(r'r#+"')


def scan_comments(source: str, is_rust: bool) -> list[int]:
    lines: list[int] = []
    i = 0
    n = len(source)
    line = 1
    in_string = False
    in_triple = False
    in_char = False

    while i < n:
        ch = source[i]
        nxt = source[i + 1] if i + 1 < n else ""

        if ch == "\n":
            line += 1
            i += 1
            continue

        if in_triple:
            if source[i : i + 3] == '"""':
                in_triple = False
                i += 3
            else:
                i += 1
            continue

        if in_string:
            if ch == "\\":
                i += 2
            elif ch == '"':
                in_string = False
                i += 1
            else:
                i += 1
            continue

        if in_char:
            if ch == "\\":
                i += 2
            elif ch == "'":
                in_char = False
                i += 1
            else:
                i += 1
            continue

        if not is_rust and source[i : i + 3] == '"""':
            in_triple = True
            i += 3
            continue

        if ch == '"':
            in_string = True
            i += 1
            continue

        if ch == "'":
            if is_rust:
                if nxt == "\\" or (i + 2 < n and source[i + 2] == "'"):
                    in_char = True
                i += 1
            else:
                in_char = True
                i += 1
            continue

        if ch == "/" and nxt == "/":
            lines.append(line)
            while i < n and source[i] != "\n":
                i += 1
            continue

        if ch == "/" and nxt == "*":
            lines.append(line)
            i += 2
            while i < n and source[i : i + 2] != "*/":
                if source[i] == "\n":
                    line += 1
                i += 1
            i += 2
            continue

        i += 1

    return lines


def check_tv_glow(path: pathlib.Path, source: str) -> list[str]:
    if "androidx.tv.material3" not in source:
        return []

    imported_lines = {line.strip() for line in source.splitlines() if line.startswith("import ")}
    tracked_calls: set[str] = set()
    if "import androidx.tv.material3.Card" in imported_lines:
        tracked_calls.add("Card")
    if "import androidx.tv.material3.Button" in imported_lines:
        tracked_calls.add("Button")
    if "import androidx.tv.material3.Button as TvButton" in imported_lines:
        tracked_calls.add("TvButton")
    if "import androidx.tv.material3.Surface" in imported_lines:
        tracked_calls.add("Surface")

    if not tracked_calls:
        return []

    violations: list[str] = []
    for match in TV_GLOW_CALL.finditer(source):
        start = match.end() - 1
        call_name = match.group(0).split("(")[0].strip()
        if call_name not in tracked_calls:
            continue

        depth = 0
        end = start
        in_str = False
        while end < len(source):
            c = source[end]
            if in_str:
                if c == "\\":
                    end += 2
                    continue
                if c == '"':
                    in_str = False
            else:
                if c == '"':
                    in_str = True
                elif c == "(":
                    depth += 1
                elif c == ")":
                    depth -= 1
                    if depth == 0:
                        break
            end += 1

        args = source[start : end + 1]
        if "glow =" not in args and "glow=" not in args:
            line = source.count("\n", 0, match.start()) + 1
            rel = path.relative_to(ROOT)
            violations.append(f"{rel}:{line}: TV {call_name} call must explicitly disable glow")

    return violations


def main() -> int:
    errors: list[str] = []

    for path in sorted(RUST_ROOT.rglob("*.rs")):
        source = path.read_text(encoding="utf-8")
        rel = path.relative_to(ROOT)
        for line in scan_comments(source, is_rust=True):
            errors.append(f"{rel}:{line}: code comment is disallowed")
        for match in RAW_STRING_START.finditer(source):
            line = source.count("\n", 0, match.start()) + 1
            errors.append(f"{rel}:{line}: raw string literal is disallowed")

    for path in sorted(KOTLIN_ROOT.rglob("*.kt")):
        source = path.read_text(encoding="utf-8")
        rel = path.relative_to(ROOT)
        for line in scan_comments(source, is_rust=False):
            errors.append(f"{rel}:{line}: code comment is disallowed")

    for directory in TV_GLOW_DIRS:
        if not directory.exists():
            errors.append(f"{directory.relative_to(ROOT)}: expected TV UI directory does not exist")
            continue
        for path in sorted(directory.rglob("*.kt")):
            source = path.read_text(encoding="utf-8")
            errors.extend(check_tv_glow(path, source))

    if errors:
        for err in errors:
            print(err, file=sys.stderr)
        return 1

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
