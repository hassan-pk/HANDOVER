#!/usr/bin/env python3
"""Builds the E2E status table (PASSED / FAILED / NOT RUN + reason) from the JUnit reports.

Never infers success: a test is PASSED only if a report lists it without failure or error. Anything
expected but absent from the reports is NOT RUN, with the reason we can tell from the stage exit
codes in build/e2e/*.rc.

Writes build/e2e/summary.md and appends it to $GITHUB_STEP_SUMMARY when set. Exit code 0 always;
the workflow decides pass/fail from the stage results.
"""
import glob
import os
import re
import sys
import xml.etree.ElementTree as ET

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
OUT = os.path.join(ROOT, "build", "e2e")
M4_REASON = "feature not merged: M4 handover screens are not on main (tag requires-m4 excluded)"
# Set by the workflow: which app was tested, and whether the requires-m4 flows were selected.
VARIANT = os.environ.get("E2E_VARIANT", "main")
APP_REF = os.environ.get("E2E_APP_REF", "this commit")
INCLUDE_M4 = os.environ.get("E2E_INCLUDE_M4") == "1"


def rc(stage):
    path = os.path.join(OUT, f"{stage}.rc")
    if not os.path.exists(path):
        return None
    return open(path).read().strip()


def cases(path):
    """Yields (classname, name, status, message, seconds) for every testcase in a JUnit file."""
    try:
        root = ET.parse(path).getroot()
    except (ET.ParseError, OSError) as e:
        print(f"cannot parse {path}: {e}", file=sys.stderr)
        return
    for tc in root.iter("testcase"):
        problem = tc.find("failure")
        if problem is None:
            problem = tc.find("error")
        skipped = tc.find("skipped")
        if problem is not None:
            text = (problem.get("message") or problem.text or "").strip()
            status, msg = "FAILED", text
        elif skipped is not None:
            status, msg = "NOT RUN", (skipped.get("message") or "skipped").strip()
        else:
            status, msg = "PASSED", ""
        yield tc.get("classname", ""), tc.get("name", ""), status, msg, tc.get("time", "")


def short(msg, limit=220):
    msg = " ".join(msg.split()).replace("|", "\\|")
    return msg if len(msg) <= limit else msg[: limit - 1] + "…"


def flow_tags(path):
    text = open(path, encoding="utf-8").read().split("\n---", 1)[0]
    m = re.search(r"^tags:\s*\[(.*?)\]", text, re.M)
    return [t.strip() for t in m.group(1).split(",")] if m else []


def main():
    rows = []  # (suite, test, status, details)

    # ── Instrumented tests ──────────────────────────────────────────────────
    reports = sorted(glob.glob(os.path.join(ROOT, "android", "**", "build", "outputs", "androidTest-results",
                                            "connected", "**", "*.xml"), recursive=True))
    seen = False
    for path in reports:
        module = os.path.relpath(path, os.path.join(ROOT, "android")).split(os.sep + "build" + os.sep)[0]
        for cls, name, status, msg, _ in cases(path):
            seen = True
            rows.append((f"Instrumented ({module})", f"{cls.split('.')[-1]}.{name}", status, short(msg)))
    if not seen:
        code = rc("instrumented")
        reason = ("emulator stage did not start" if code is None
                  else f"connectedDebugAndroidTest exited {code} without a JUnit report (see instrumented.log)")
        rows.append(("Instrumented", "connectedDebugAndroidTest", "NOT RUN", reason))

    # ── Maestro flows ───────────────────────────────────────────────────────
    report = os.path.join(ROOT, "build", "maestro", "report.xml")
    results = {name: (status, msg) for _, name, status, msg, _ in cases(report)} if os.path.exists(report) else {}
    maestro_rc = rc("maestro")
    for flow in sorted(glob.glob(os.path.join(ROOT, ".maestro", "flows", "*.yaml"))):
        name = os.path.splitext(os.path.basename(flow))[0]
        if "requires-m4" in flow_tags(flow) and not INCLUDE_M4:
            rows.append(("Maestro", name, "NOT RUN", M4_REASON))
        elif name in results:
            status, msg = results[name]
            detail = short(msg)
            if status == "FAILED":
                detail += f" (screenshots: artifact e2e-{VARIANT}-maestro, {name})"
            rows.append(("Maestro", name, status, detail))
        else:
            if maestro_rc is None:
                reason = "Maestro stage did not start (an earlier step failed)"
            elif maestro_rc.startswith("not-run"):
                reason = maestro_rc.split(":", 1)[-1].strip()
            else:
                reason = f"no result in report.xml (maestro exit {maestro_rc}; see maestro.log)"
            rows.append(("Maestro", name, "NOT RUN", reason))
    rows.append(("Manual only", "QR scan with the real camera", "NOT RUN",
                 "the emulator camera cannot see a printed label; the resolution path is covered by "
                 "05_qr_deep_link (handover://a/<token>)"))

    # ── Backend (no device) ─────────────────────────────────────────────────
    backend = os.path.join(OUT, "backend-junit.xml")
    if os.path.exists(backend):
        for _, name, status, msg, _ in cases(backend):
            rows.append(("Backend (local Supabase)", name, status, short(msg)))
    else:
        rows.append(("Backend (local Supabase)", "verify-backend.sh", "NOT RUN",
                     "local stack, seed or Edge Functions step failed before it (see job log)"))

    counts = {s: sum(1 for r in rows if r[2] == s) for s in ("PASSED", "FAILED", "NOT RUN")}
    icon = {"PASSED": "PASSED", "FAILED": "**FAILED**", "NOT RUN": "NOT RUN"}
    lines = [
        f"## Android E2E results: {VARIANT}",
        "",
        f"App under test: `{APP_REF}` (Maestro flows tagged requires-m4: "
        f"{'included' if INCLUDE_M4 else 'excluded'}).",
        "",
        f"**{counts['PASSED']} passed · {counts['FAILED']} failed · {counts['NOT RUN']} not run.** "
        "A test is PASSED only if a JUnit report lists it as passing; compiling is never counted.",
        "",
        "| Suite | Test | Result | Details |",
        "|---|---|---|---|",
    ]
    lines += [f"| {s} | `{t}` | {icon[st]} | {d} |" for s, t, st, d in rows]
    lines += ["", f"Artifacts: `e2e-{VARIANT}-instrumented-reports`, `e2e-{VARIANT}-maestro` (JUnit, screenshots, "
              f"debug output), `e2e-{VARIANT}-logs` (logcat, Supabase and Edge Function logs, stage logs).", ""]
    md = "\n".join(lines)
    os.makedirs(OUT, exist_ok=True)
    open(os.path.join(OUT, "summary.md"), "w", encoding="utf-8").write(md)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as f:
            f.write(md)
    print(md)


if __name__ == "__main__":
    main()
