#!/usr/bin/env python3
"""Build FACTORY-COMPLETE.md from the individual spec files.

Usage:  python3 build-complete.py
Output: FACTORY-COMPLETE.md (same directory)

Rules:
- Chapters in numeric order (README as intro, then 01..17).
- Headings are demoted by one level (H1 -> H2, ...), but never inside fenced
  code blocks.
- Relative links stay valid because the output lives in the same directory.
- The output is generated; edit the individual files, then re-run this script.
"""

from __future__ import annotations

import datetime as _dt
import pathlib
import re

HERE = pathlib.Path(__file__).resolve().parent
OUT = HERE / "FACTORY-COMPLETE.md"

ORDER = ["README.md"] + [f"{n:02d}-" for n in range(1, 18)]

TITLES = {
    "README.md": "Einleitung, Index und Lesepfade",
    "01": "QOC Architektur",
    "02": "Session Engine",
    "03": "Workflow Engine",
    "04": "Factory & Begriffe",
    "05": "Workflow-Übersicht: wf_greenfield_01_14",
    "06": "Agent-Definitionen",
    "07": "Handoff-Formate",
    "08": "Deterministische Nodes",
    "09": "Error-Handling",
    "10": "Quality Gates",
    "11": "ArchUnit-Regeln",
    "12": "Execution-Flow",
    "13": "Subworkflows",
    "14": "ContextAssembler & ExecutionPolicy",
    "15": "Konfiguration",
    "16": "Blocker-Recovery",
    "17": "Test-Infrastruktur",
}


def discover(prefix: str) -> pathlib.Path:
    if prefix == "README.md":
        return HERE / "README.md"
    matches = sorted(p for p in HERE.glob(prefix + "*.md") if p.name != OUT.name)
    if not matches:
        raise SystemExit(f"no file for prefix {prefix}")
    return matches[0]


def demote(text: str) -> str:
    """Demote ATX headings by one level outside fenced code blocks."""
    out: list[str] = []
    fence: str | None = None
    for line in text.splitlines():
        stripped = line.lstrip()
        if fence is None:
            if stripped.startswith("```") or stripped.startswith("~~~"):
                fence = stripped[:3]
                out.append(line)
                continue
            m = re.match(r"^(#{1,5})\s+(.*)$", line)
            if m:
                out.append("#" + m.group(1) + " " + m.group(2))
            else:
                out.append(line)
        else:
            out.append(line)
            if stripped.startswith(fence):
                fence = None
    return "\n".join(out)


def main() -> None:
    chapters = []
    toc = []
    for prefix in ORDER:
        path = discover(prefix)
        text = path.read_text(encoding="utf-8").strip()
        # Drop the file's own H1 (it becomes the chapter title).
        lines = text.splitlines()
        if lines and re.match(r"^#\s+", lines[0]):
            title = re.sub(r"^#\s+", "", lines[0]).strip()
            text = "\n".join(lines[1:]).strip()
        else:
            title = TITLES.get(prefix, path.stem)
        if prefix == "README.md":
            title = "00 — Einleitung, Index und Lesepfade"
        anchor = re.sub(r"[^a-z0-9]+", "-", title.lower()).strip("-")
        toc.append(f"- [{title}](#{anchor})")
        chapters.append((title, demote(text)))

    now = _dt.datetime.now().strftime("%Y-%m-%d %H:%M")
    parts: list[str] = []
    parts.append("# QOC Software Factory — Gesamtdokumentation (konsolidiert)")
    parts.append("")
    parts.append(
        "> **Generiert:** " + now + " · **Quelle:** die 18 Einzeldateien in "
        "`docs/factory-spec/`\n"
        "> **Regel:** Diese Datei ist ein Build-Artefakt. Änderungen immer in den "
        "Einzeldateien vornehmen und `python3 build-complete.py` erneut ausführen."
    )
    parts.append("")
    parts.append("## Inhalt")
    parts.append("")
    parts.extend(toc)
    parts.append("")
    parts.append("## Empfohlene Lesepfade")
    parts.append("")
    parts.append("| Zielgruppe | Reihenfolge |")
    parts.append("|---|---|")
    parts.append("| Neu im Projekt | 01 → 02 → 03 → 04 → 09 → 05 → 12 |")
    parts.append("| Agent-Entwickler | 04 → 06 → 07 → 09 → 14 |")
    parts.append("| Gate-/CI-Entwickler | 09 → 10 → 11 → 13 → 17 |")
    parts.append("| Workflow-Editor | 03 → 05 → 08 → 12 |")
    parts.append("| Betrieb/Debug | 09 → 15 → 16 → 17 |")
    parts.append("")

    for title, body in chapters:
        parts.append("---")
        parts.append("")
        parts.append(f"## {title}")
        parts.append("")
        parts.append(body)
        parts.append("")

    OUT.write_text("\n".join(parts).rstrip() + "\n", encoding="utf-8")
    lines = OUT.read_text(encoding="utf-8").count("\n") + 1
    print(f"wrote {OUT} ({lines} lines)")


if __name__ == "__main__":
    main()
