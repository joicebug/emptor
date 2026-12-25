"""Run current engine tests against fixed development inputs, without a device or model."""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import subprocess
import tempfile
import xml.etree.ElementTree as ET

from score import table

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
SPRINT = HERE / "sprint24"
# Page order follows the recorded index, not numeric order. Repeated share 09 is deduplicated.
CASES = {
    "read01": ("001 002 003 004", "ABBB"),
    "read07": ("030 031 032", "AB-"),
    "read08": ("034 033 035", "AB-"),
    "share07": ("030 031 032", "AB-"),
    "share09": ("031 033", "A-"),
    "image07": ("030 031 032", "AB-"),
    "image08": ("034 033 035", "AB-"),
}
EXCLUDED = {"share08": "034/033/035", "image10": "007"}
SUITES = ("V3SelectionAndVisualTest", "SelectionFactsReplay", "V3OcrNoiseTest", "V3PassRechargeTest")


def metrics(rows: dict[str, dict[str, str]]) -> dict:
    options = table(HERE / "t1-options.tsv", ("id", "selected", "share_state"))
    groups = {}
    selections = {}
    for case, (order, expected) in CASES.items():
        batch = [r for r in rows.values() if r["channel"] + r["case"] == case]
        if [r["page"] for r in batch] != order.split():
            raise ValueError(f"{case} 材料缺失、重复或乱序")
        keys = {"-": "-"}
        pattern = ""
        for row in batch:
            if not row["group"]:
                raise ValueError("未归类须明确记为 -")
            pattern += keys.setdefault(row["group"], chr(64 + len(keys)))
            # 01 is the purchase journey. Selection metric covers only explicit option controls.
            if case == "read01":
                continue
            answer = options[row["page"]]
            if answer["selected"] == "未选":
                continue
            if row["channel"] == "share" and not answer["share_state"].startswith("已选："):
                continue
            selections.setdefault(row["channel"], []).append(row["selected"] == answer["selected"])
        groups[case] = pattern
    if len(rows) != sum(len(pattern) for pattern in groups.values()) + len(EXCLUDED):
        raise ValueError("回放材料总数错误")
    for case, page in EXCLUDED.items():
        if [r["page"] for r in rows.values() if r["channel"] + r["case"] == case] != [page]:
            raise ValueError("排除项变化，请复核分母")
    hits = sum(pattern == CASES[case][1] for case, pattern in groups.items())
    return {"归组": [hits, len(groups)], "归组明细": groups,
            "选档": [sum(map(sum, selections.values())), sum(map(len, selections.values()))],
            "分入口选档": {k: [sum(v), len(v)] for k, v in selections.items()}}


def report(facts: Path, corrections: Path | None = None) -> dict:
    rows = table(facts, ("id", "channel", "case", "page", "group", "selected"))
    first = metrics(rows)
    edits = table(corrections, ("id", "group", "selected", "note")) if corrections else {}
    for key, edit in edits.items():
        if key not in rows or not edit["note"] or not edit["group"]:
            raise ValueError("纠正需已有材料编号、组号、依据")
        rows[key].update(group=edit["group"], selected=edit["selected"])
    return {"首次": first, "纠正数": len(edits), "纠正后": metrics(rows) if edits else None}


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--corrections", type=Path)
    parser.add_argument("--facts", type=Path, help="另存首次结果到新文件")
    args = parser.parse_args()
    gradle = os.environ.get("EMPTOR_GRADLE", str(ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")))
    with tempfile.TemporaryDirectory() as work:
        facts = Path(work) / "facts.tsv"
        env = dict(os.environ, EMPTOR_REPLAY_DIR=str(SPRINT), EMPTOR_REPLAY_OUT=str(facts))
        cmd = [gradle, "--offline", "--no-build-cache", "-I", "docs/plan/review-20261223/repro/check.gradle",
               f"-PreviewTestDir={SPRINT / 'replay'}", ":engine:testDebugUnitTest", "--rerun"]
        for suite in SUITES:
            cmd.extend(["--tests", "*" + suite])
        subprocess.run(cmd, cwd=ROOT, env=env, check=True)
        results = ROOT / "engine/build/test-results/testDebugUnitTest"
        counts = {}
        for suite in SUITES:
            xml, = results.glob(f"TEST-*.{suite}.xml")
            attrs = ET.parse(xml).getroot().attrib
            if any(int(attrs[k]) for k in ("skipped", "errors", "failures")) or not int(attrs["tests"]):
                raise ValueError(f"{suite} 未全部通过")
            counts[suite] = int(attrs["tests"])
        if args.facts:
            with args.facts.open("xb") as out:
                out.write(facts.read_bytes())
        result = report(facts, args.corrections)
        print(json.dumps({"单测": counts, **result}, ensure_ascii=False, indent=2))
        if result["首次"]["归组明细"]["share09"] != "A-":
            raise ValueError("033 分享材料没有选档原文，应保留未归类")


if __name__ == "__main__":
    main()
