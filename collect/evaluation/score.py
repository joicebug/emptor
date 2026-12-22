"""Offline scoring. The app receives page text only, never these tables."""
from __future__ import annotations

import argparse
import csv
import hashlib
import json
import re
import statistics
import unicodedata
from collections import Counter
from pathlib import Path

LABELS = ("category", "target", "spec")
FIRST = ("id", "status", *LABELS, "ms", "note")
STATUSES = {"ok", "no_target", "missed", "timeout", "ungrouped", "untitled", "manual", "error"}


def normalize(value: str) -> str:
    # General NFKC would also collapse distinct model names such as X² and X2.
    return "".join(
        unicodedata.normalize("NFKC", ch)
        if unicodedata.decomposition(ch).startswith(("<wide>", "<narrow>")) else ch
        for ch in value if not ch.isspace()
    )


def table(path: Path, required: tuple[str, ...]) -> dict[str, dict[str, str]]:
    rows = {}
    with path.open(encoding="utf-8-sig", newline="") as stream:
        reader = csv.DictReader(stream, delimiter="\t")
        columns = reader.fieldnames or []
        if not set(required) <= set(columns) or len(set(columns)) != len(columns):
            raise ValueError(f"{path.name} 列名错误，应包含 {required}")
        for row in reader:
            key = row["id"]
            if not key or key in rows or None in row or None in row.values():
                raise ValueError(f"{path.name} 第 {reader.line_num} 行重复或缺列")
            rows[key] = {k: v.strip() for k, v in row.items()}
    return rows


def prepare(pages: Path, out: Path, version: str, device: str, network: str, timeout: int,
            *, titles_only: bool = False) -> None:
    """Generate neutral, empty recording sheets in a new directory."""
    ids = sorted(p.stem for p in pages.glob("*.txt"))
    if not ids or any(not re.fullmatch(r"[0-9]{3,6}", key) for key in ids):
        raise ValueError("页面应使用 3 到 6 位数字编号")
    if timeout <= 0 or not all(v.strip() for v in (version, device, network)):
        raise ValueError("请指定版本、设备、网络和正数超时时间")
    digests = {i: hashlib.sha256((pages / f"{i}.txt").read_bytes()).hexdigest() for i in ids}
    if len(set(digests.values())) != len(ids):
        raise ValueError("有完全重复的输入，请检查任务独立性")
    out.mkdir(parents=True, exist_ok=False)
    manifest = dict(version=version, device=device, network=network, timeout_ms=timeout,
                    titles_only=titles_only, pages=digests)
    (out / "run.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n",
                                  encoding="utf-8", newline="\n")
    for name, fields in (("first", FIRST), ("corrections", ("id", *LABELS, "note"))):
        with (out / f"{name}.tsv").open("x", encoding="utf-8", newline="") as stream:
            writer = csv.DictWriter(stream, fields, delimiter="\t", lineterminator="\n")
            writer.writeheader()
            if name == "first":
                writer.writerows({"id": key} for key in ids)


def score(run: Path, key_file: Path) -> dict:
    manifest = json.loads((run / "run.json").read_text(encoding="utf-8"))
    key = table(key_file, ("id", *LABELS))
    first = table(run / "first.tsv", FIRST)
    changes = table(run / "corrections.tsv", ("id", *LABELS, "note"))
    if not key or key.keys() != first.keys() or key.keys() != manifest["pages"].keys():
        raise ValueError("标准答案、首次结果、任务清单的编号必须完全一致")
    if not changes.keys() <= key.keys():
        raise ValueError("纠正表含未知编号")
    counts = Counter()
    failures = []
    times = []
    for i, row in first.items():
        category, target, spec = (normalize(key[i][k]) for k in LABELS)
        if bool(target) != bool(category) or (spec and not target):
            raise ValueError(f"{i} 标注不完整")
        status = row["status"]
        if status not in STATUSES or not row["ms"].isascii() or not row["ms"].isdigit():
            raise ValueError(f"{i} 缺少合法的首次状态或耗时")
        ms = int(row["ms"])
        times.append(ms)
        if ms > manifest["timeout_ms"]:
            status = "timeout"
        if status == "no_target" and any(row[k] for k in LABELS):
            raise ValueError(f"{i} 无目标结果不应填写识别标签")
        if status == "ok" and not row["target"]:
            raise ValueError(f"{i} 自动命中必须有原始商品名")
        counts[status] += 1
        counts["positive" if target else "negative"] += 1
        counts["visible"] += bool(spec)
        auto = status == "ok"
        named = normalize(row["target"])
        hit = auto and bool(target) and target == named
        category_hit = auto and bool(category) and normalize(row["category"]) == category
        spec_hit = hit and bool(spec) and normalize(row["spec"]) == spec
        false_target = not target and auto and bool(named)
        counts["category_hits"] += category_hit
        counts["target_hits"] += hit
        counts["spec_hits"] += spec_hit
        counts["false_targets"] += false_target
        if target:
            if not hit or (not manifest["titles_only"] and (not category_hit or (spec and not spec_hit))):
                failures.append(i)
        elif status != "no_target":
            failures.append(i)
        final = changes.get(i)
        if final is None:
            counts["final_category_hits"] += category_hit
            counts["final_target_hits"] += hit
            counts["final_spec_hits"] += spec_hit
            counts["final_false_targets"] += false_target
        else:
            if not final["note"] or (target and not final["target"]):
                raise ValueError(f"{i} 请写明纠正后的目标和依据")
            if not final["target"] and (final["spec"] or final["category"]):
                raise ValueError(f"{i} 清除误报后不应保留品类或档位")
            corrected = bool(target) and target == normalize(final["target"])
            counts["final_category_hits"] += bool(category) and category == normalize(final["category"])
            counts["final_target_hits"] += corrected
            counts["final_spec_hits"] += corrected and bool(spec) and spec == normalize(final["spec"])
            counts["final_false_targets"] += not target and bool(final["target"])

    def ratio(metric: str, base: str) -> dict:
        n, total = counts[metric], counts[base]
        return {"n": n, "total": total, "percent": round(100 * n / total, 2) if total else None}

    titles_only = manifest["titles_only"]
    return {
        "setup": {k: v for k, v in manifest.items() if k != "pages"},
        "tasks": len(first), "statuses": {k: counts[k] for k in sorted(STATUSES)},
        "first_category": None if titles_only else ratio("category_hits", "positive"),
        "first_target": ratio("target_hits", "positive"),
        "first_target_and_spec": None if titles_only else ratio("spec_hits", "visible"),
        "false_target": ratio("false_targets", "negative"),
        "corrections": len(changes),
        "after_category": None if titles_only else ratio("final_category_hits", "positive"),
        "after_target": ratio("final_target_hits", "positive"),
        "after_target_and_spec": None if titles_only else ratio("final_spec_hits", "visible"),
        "after_false_target": ratio("final_false_targets", "negative"),
        "median_ms": statistics.median(times), "review": failures,
    }


def main() -> None:
    parser = argparse.ArgumentParser(description="C 组材料识别评测（不联网）")
    commands = parser.add_subparsers(dest="action", required=True)
    init = commands.add_parser("prepare")
    init.add_argument("pages", type=Path)
    init.add_argument("out", type=Path)
    for field in ("version", "device", "network"):
        init.add_argument(f"--{field}", required=True)
    init.add_argument("--timeout-ms", type=int, required=True)
    init.add_argument("--titles-only", action="store_true", help="只评估离线组名，不计算品类与档位")
    evaluate = commands.add_parser("score")
    evaluate.add_argument("run", type=Path)
    evaluate.add_argument("key", type=Path)
    args = parser.parse_args()
    try:
        if args.action == "prepare":
            prepare(args.pages, args.out, args.version, args.device, args.network, args.timeout_ms,
                    titles_only=args.titles_only)
        else:
            print(json.dumps(score(args.run, args.key), ensure_ascii=False, indent=2))
    except (OSError, ValueError, KeyError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
