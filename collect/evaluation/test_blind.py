import csv
from collections import Counter
from pathlib import Path
import tempfile
import unittest

from blind import QUOTAS, audit, create
from score import LABELS, table


class BlindTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name) / "blind"
        create(self.root)
        self.private = self.root / "private"
        self.tasks = table(self.private / "allocation.tsv", ("id", "quota"))

    def test_anonymous_blank_labels_and_balanced_trials(self):
        self.assertEqual(Counter(r["quota"] for r in self.tasks.values()), QUOTAS)
        for who in ("B", "C"):
            labels = table(self.root / who / "labels.tsv", ("id", *LABELS))
            self.assertEqual(labels.keys(), self.tasks.keys())
            self.assertTrue(all(not any(r[k] for k in LABELS) and "quota" not in r for r in labels.values()))
        with (self.root / "experience.tsv").open(encoding="utf-8") as f:
            trials = list(csv.DictReader(f, delimiter="\t"))
        self.assertEqual(Counter(t["participant"] for t in trials), {f"P{i:02}": 2 for i in range(1, 13)})
        balance = Counter((t["order"], t["task"], t["mode"]) for t in trials)
        self.assertEqual(len(balance), 8)
        self.assertEqual(set(balance.values()), {3})
        with self.assertRaises(FileExistsError):
            create(self.root)
        with self.assertRaises(ValueError):
            create(Path(__file__).parent / "blind-test")

    def test_audit_rejects_missing_overlapping_or_duplicate_sources(self):
        with self.assertRaises(ValueError):
            audit(self.root)
        with (self.private / "development.tsv").open("a", encoding="utf-8") as f:
            f.write("开发店\t模板一\n")
        with (self.private / "allocation.tsv").open("w", encoding="utf-8") as f:
            f.write("id\tquota\tmerchant\ttemplate\tsource_note\n")
            for i, task in self.tasks.items():
                f.write(f"{i}\t{task['quota']}\t新店\t模板一\t合成\n")
                (self.root / "pages" / f"{i}.txt").write_text("相同", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "template"):
            audit(self.root)
        path = self.private / "allocation.tsv"
        path.write_text(path.read_text(encoding="utf-8").replace("模板一", "模板二"), encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "重复"):
            audit(self.root)
        for i in self.tasks:
            (self.root / "pages" / f"{i}.txt").write_text(i, encoding="utf-8")
        audit(self.root)
        self.assertEqual(len(table(self.private / "hashes.tsv", ("id", "sha256"))), 150)
