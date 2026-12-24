"""Create blank, anonymous forms outside the repository. Never create pretend answers."""
from __future__ import annotations

import argparse
from collections import Counter
import csv
import hashlib
from pathlib import Path
import random

from score import LABELS, normalize, table

HERE = Path(__file__).resolve().parent
CATEGORIES = ("普通实物", "二手", "网课", "充值", "订阅", "到店服务（次卡）")
QUOTAS = {**dict.fromkeys(CATEGORIES, 20), "无目标": 30}


def sheet(path: Path, fields: tuple[str, ...], rows=()) -> None:
    with path.open("x", encoding="utf-8", newline="") as stream:
        writer = csv.DictWriter(stream, fields, delimiter="\t", lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)


def create(root: Path) -> None:
    root = root.resolve()
    if root.is_relative_to(HERE.parents[1]):
        raise ValueError("盲测目录必须放在仓库外")
    root.mkdir(parents=True, exist_ok=False)
    for folder in ("pages", "B", "C", "private"):
        (root / folder).mkdir()
    ids = random.SystemRandom().sample(range(100000, 1000000), 150)
    slots = list(Counter(QUOTAS).elements())
    tasks = sorted(zip(ids, slots, strict=True))
    private = root / "private"
    sheet(private / "allocation.tsv", ("id", "quota", "merchant", "template", "source_note"),
          (dict(id=i, quota=q) for i, q in tasks))
    for labeler in ("B", "C"):
        sheet(root / labeler / "labels.tsv", ("id", *LABELS, "page", "note", "done"),
              (dict(id=i) for i, _ in tasks))
    sheet(private / "disputes.tsv",
          ("id", "field", "B", "C", "evidence_B", "evidence_C", "decision", "reviewer", "reason"))
    sheet(private / "changes.tsv", ("id", "version", "field", "before", "after", "evidence", "denominator"))
    sheet(private / "development.tsv", ("merchant", "template"),
          (dict(merchant=m) for m in sorted(development_merchants())))
    trials = []
    for i in range(12):
        modes = ["普通浏览", "助手辅助"]
        sets = ["X", "Y"]
        if i % 2:
            modes.reverse()
        if i % 4 >= 2:
            sets.reverse()
        for order in range(2):
            trials.append(dict(participant=f"P{i + 1:02}", order=order + 1, mode=modes[order], task=sets[order]))
    sheet(root / "experience.tsv", ("participant", "order", "mode", "task", "required", "omitted",
          "seconds", "help_count", "choice_reason", "undo_preference", "refuse_comparison",
          "delivery_difference", "note"), trials)


def development_merchants() -> set[str]:
    return {r["merchant"] for file in ("development.tsv", "t1-options.tsv")
            for r in table(HERE / file, ("id", "merchant")).values() if r["merchant"] not in ("", "—")}


def audit(root: Path) -> None:
    private = root / "private"
    tasks = table(private / "allocation.tsv", ("id", "quota", "merchant", "template", "source_note"))
    if Counter(r["quota"] for r in tasks.values()) != QUOTAS:
        raise ValueError("任务配额错误")
    if {p.name for p in (root / "pages").iterdir()} != {i + ".txt" for i in tasks}:
        raise ValueError("原文编号与分配表不一致")
    dev = {"merchant": {normalize(m) for m in development_merchants()}, "template": set()}
    with (private / "development.tsv").open(encoding="utf-8-sig") as stream:
        for row in csv.DictReader(stream, delimiter="\t"):
            for field in dev:
                if value := normalize(row[field]):
                    dev[field].add(value)
    if not dev["template"]:
        raise ValueError("先登记开发集模板")
    digests = {}
    for i, row in tasks.items():
        if len(i) != 6 or not i.isascii() or not i.isdigit() or not row["source_note"]:
            raise ValueError(f"{i} 编号无效或缺独立来源说明")
        for field in dev:
            if not row[field] or normalize(row[field]) in dev[field]:
                raise ValueError(f"{i} 缺 {field} 或与开发集重叠")
        raw = (root / "pages" / f"{i}.txt").read_bytes()
        digest = hashlib.sha256(raw).hexdigest()
        if not raw.decode("utf-8-sig").strip() or digest in digests.values():
            raise ValueError(f"{i} 原文为空或重复")
        digests[i] = digest
    sheet(private / "hashes.tsv", ("id", "sha256"), (dict(id=i, sha256=d) for i, d in digests.items()))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("action", choices=["create", "audit"])
    parser.add_argument("root", type=Path)
    args = parser.parse_args()
    (create if args.action == "create" else audit)(args.root)
