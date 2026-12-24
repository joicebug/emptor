import csv
import hashlib
import json
import tempfile
import unittest
from pathlib import Path

import jsonschema

from replay import CASES, EXCLUDED, report
from score import FIRST, normalize, prepare, score, table

HERE = Path(__file__).parent


class EvaluationTest(unittest.TestCase):
    def setUp(self) -> None:
        workspace = tempfile.TemporaryDirectory()
        self.addCleanup(workspace.cleanup)
        root = Path(workspace.name)
        self.run_dir = root / "results"
        self.key = root / "key.tsv"
        self.key.write_text("id\tcategory\ttarget\tspec\n001\t网课\t写作课\t基础班\n"
                            "002\t网课\t摄影课\t\n003\t\t\t\n004\t\t\t\n", encoding="utf-8")
        pages = root / "pages"
        pages.mkdir()
        for i in range(1, 5):
            (pages / f"{i:03}.txt").write_text(f"sample {i}", encoding="utf-8")
        prepare(pages, self.run_dir, "debug", "emulator", "offline", 2000)
        self.first = self.run_dir / "first.tsv"

    def test_sprint_inputs_are_aligned_and_unlabeled(self) -> None:
        base = HERE / "sprint24"
        key = table(base / "expectations.tsv", ("id", "scenario", "expected"))
        self.assertEqual(set(key), {str(i) for i in range(401, 417)})
        for i, row in key.items():
            page = base / "inputs" / i
            lines = page.with_suffix(".txt").read_text(encoding="utf-8").splitlines()
            tree = json.loads(page.with_suffix(".json").read_text(encoding="utf-8"))
            self.assertEqual(lines, [n["text"] for n in tree["root"]["children"]])
            self.assertFalse(tree["truncated"])
            self.assertNotIn(row["expected"], "\n".join(lines))
            self.assertNotRegex(" ".join(lines), r"T[1-5]|正例|反例|预期|测试编号")
            png = page.with_suffix(".png").read_bytes()
            self.assertTrue(png.startswith(b"\x89PNG\r\n\x1a\n"))
            self.assertTrue(png.endswith(b"IEND\xaeB`\x82"))

    def test_replay_separates_group_selection_and_corrections(self) -> None:
        facts = self.run_dir / "facts.tsv"
        edits = self.run_dir / "edits.tsv"
        records = ["id\tchannel\tcase\tpage\tgroup\tselected"]
        for case, (pages, pattern) in {**CASES, **{k: (v, "-") for k, v in EXCLUDED.items()}}.items():
            for page, group in zip(pages.split(), pattern, strict=True):
                records.append(f"{case}_{page}\t{case[:-2]}\t{case[-2:]}\t{page}\t{group}\t")
        facts.write_text("\n".join(records), encoding="utf-8")
        self.assertIsNone(report(facts)["纠正后"])
        edits.write_text("id\tgroup\tselected\tnote\nread07_030\tB\t基础班\t模拟更正", encoding="utf-8")
        result = report(facts, edits)
        self.assertEqual(result["首次"]["归组"], [7, 7])
        self.assertEqual(result["首次"]["选档"], [0, 11])
        self.assertEqual(result["纠正后"]["归组"], [6, 7])
        self.assertEqual(result["纠正后"]["选档"], [1, 11])
        facts.write_text("\n".join(records[:-1]), encoding="utf-8")
        with self.assertRaises(ValueError):
            report(facts)

    def record(self, first: str) -> None:
        header = "\t".join(FIRST) + "\n"
        self.first.write_text(header + first + "\n002\tok\t网课\t摄影课\t\t2001\t\n"
                              "003\tok\t网课\t广告\t\t90\t\n004\tno_target\t\t\t\t100\t\n",
                              encoding="utf-8")

    def test_corrections_and_timeouts_are_separate(self) -> None:
        self.record("001\tmanual\t网课\t写作课\t基础班\t500\t需手选")
        with (self.run_dir / "corrections.tsv").open("a", encoding="utf-8") as dst:
            dst.write("001\t网课\t写作课\t基础班\t手动点选\n")
            dst.write("003\t\t\t\t移除推荐广告\n")
        report = score(self.run_dir, self.key)
        self.assertEqual(report["first_category"]["n"], 0)
        self.assertEqual(report["first_target"]["n"], 0)
        self.assertEqual(report["first_target_and_spec"]["total"], 1)
        self.assertEqual(report["after_category"]["n"], 1)
        self.assertEqual(report["after_target_and_spec"]["n"], 1)
        self.assertEqual(report["false_target"]["percent"], 50)
        self.assertEqual(report["after_false_target"]["n"], 0)
        self.assertEqual(report["statuses"]["timeout"], 1)
        self.assertEqual(report["review"], ["001", "002", "003"])

    def test_spec_alone_does_not_count(self) -> None:
        self.record("001\tok\t网课\t英语课\t基础班\t110\t")
        self.assertEqual(score(self.run_dir, self.key)["first_target_and_spec"]["n"], 0)
        self.record("001\tok\t网课\t写 作 课\t基础班\t110\t")
        self.assertEqual(score(self.run_dir, self.key)["first_target_and_spec"]["n"], 1)

    def test_only_width_and_whitespace_are_normalized(self) -> None:
        self.assertEqual(normalize("Ｘ ２　套装"), "X2套装")
        self.assertNotEqual(normalize("X²"), normalize("X2"))

    def test_missing_duplicate_and_unfinished_rows_fail_closed(self) -> None:
        with self.assertRaises(ValueError):
            score(self.run_dir, self.key)
        self.record("001\tok\t网课\t写作课\t基础班\t110\t")
        rows = self.first.read_text(encoding="utf-8").splitlines()
        for invalid in [rows[:-1], rows + [rows[1]]]:
            self.first.write_text("\n".join(invalid), encoding="utf-8")
            with self.assertRaises(ValueError):
                score(self.run_dir, self.key)

    def test_recording_sheets_do_not_include_the_key_or_replace_first_results(self) -> None:
        self.assertNotIn("写作课", self.first.read_text(encoding="utf-8"))
        with self.assertRaises(FileExistsError):
            prepare(HERE / "pages", self.run_dir, "debug", "emulator", "offline", 100)

    def test_recorded_rule_only_run_does_not_claim_category_or_spec_results(self) -> None:
        folder = HERE / "results" / "20261222-rule-only"
        manifest = json.loads((folder / "run.json").read_text(encoding="utf-8"))
        for i, digest in manifest["pages"].items():
            self.assertEqual(digest, hashlib.sha256((HERE / "pages" / f"{i}.txt").read_bytes()).hexdigest())
        report = score(folder, HERE / "development.tsv")
        self.assertIsNone(report["first_category"])
        self.assertIsNone(report["first_target_and_spec"])
        self.assertEqual(report["first_target"]["n"], 3)
        self.assertEqual(report["false_target"]["n"], 2)
        self.assertEqual(report["after_target"]["n"], 4)

    def test_t1_actual_bundles_and_anchors(self) -> None:
        schema = HERE.parents[1] / "contracts" / "schemas" / "capture_bundle.schema.json"
        validate = jsonschema.Draft202012Validator(json.loads(schema.read_text(encoding="utf-8"))).validate
        root = HERE / "t1"
        bundles = sorted(root.glob("materials/*/cap_*.bundle.json"))
        self.assertEqual(6, len(bundles))

        def visit(node: dict):
            x, y, right, bottom = node["box"]
            self.assertTrue(0 <= x <= right <= 100 and 0 <= y <= bottom <= 100)
            if node["text"]:
                yield node["text"]
            for child in node["children"]:
                yield from visit(child)

        for i, path in enumerate(bundles, start=1):
            meta = json.loads(path.read_text(encoding="utf-8"))
            validate(meta)
            self.assertEqual(("1.2", "A11Y_TREE", "OBSERVED", "USER_CAPTURE"),
                             tuple(meta[k] for k in ("schema_version", "source_kind", "provenance", "trigger")))
            self.assertEqual(meta["session_id"], path.parent.name)
            self.assertNotIn("material_id", meta)
            self.assertNotIn("seq", meta)
            raw = path.with_suffix("").with_suffix(".json")
            self.assertEqual(root / meta["raw_path"], raw)
            self.assertEqual(root / meta["screenshot_path"], raw.with_suffix(".png"))
            self.assertTrue(raw.with_suffix(".png").read_bytes().startswith(b"\x89PNG\r\n\x1a\n"))
            tree = json.loads(raw.read_text(encoding="utf-8"))
            self.assertFalse(tree["truncated"])
            lines = list(visit(tree["root"]))
            expected = (HERE / "pages" / f"{i:03}.txt").read_text(encoding="utf-8").splitlines()
            self.assertEqual(expected, lines[:len(expected)])
            self.assertNotIn(f"{i:03}", lines)

    def test_capture_log_covers_each_page_once_per_run_in_order(self) -> None:
        path = HERE / "results" / "20261222-capture" / "pages.tsv"
        with path.open(encoding="utf-8", newline="") as stream:
            rows = list(csv.DictReader(stream, delimiter="\t"))
        self.assertEqual(len(rows), len({r["bundle"] for r in rows}))
        batches = {(r["api"], r["batch"]) for r in rows}
        self.assertEqual(batches, {("35", "local"), ("35", "confirm"), ("30", "confirm"), ("29", "confirm")})
        for api, batch in batches:
            run = [r for r in rows if (r["api"], r["batch"]) == (api, batch)]
            self.assertEqual([r["id"] for r in run], [f"{i:03}" for i in range(1, 25)])
            self.assertEqual([int(r["seq"]) for r in run], list(range(1, 25)))
            self.assertEqual(len({r["material_id"] for r in run}), len(run))
            self.assertTrue(all(r["truncated"] == "NO" for r in run))
            if batch == "local":
                actual = sorted(f.name for f in (HERE / "t1").rglob("*.bundle.json"))
                self.assertEqual(actual, [r["bundle"] for r in run[:6]])

    def test_supplement_is_separate_from_scored_pages(self) -> None:
        extras = {p.stem: p.read_text(encoding="utf-8") for p in (HERE / "supplement").glob("*.txt")}
        self.assertEqual(set(extras), {"025", "026", "027", "028", "029"})
        self.assertFalse(extras.keys() & table(HERE / "development.tsv", ("id",)).keys())
        self.assertIn("仅直播，不支持回放", extras["025"])
        self.assertIn("仅新用户", extras["026"])
        self.assertIn("教材包邮", extras["029"])

    def test_development_key_matches_raw_pages(self) -> None:
        rows = table(HERE / "development.tsv", ("id", "scenario", "page", "category", "target", "spec"))
        self.assertEqual(set(rows), {p.stem for p in (HERE / "pages").glob("*.txt")})
        self.assertEqual({r["scenario"] for r in rows.values()}, {"T1", "T2", "T3", "T4", "T5"})
        for i, row in rows.items():
            text = (HERE / "pages" / f"{i}.txt").read_text(encoding="utf-8")
            for field in ["target", "spec"]:
                self.assertIn(normalize(row[field]), normalize(text), (i, field))
            self.assertNotIn("未写回放期限", text)
        self.assertEqual(rows["018"]["spec"], "")
        self.assertFalse(rows["006"]["target"])
        self.assertTrue(rows["023"]["spec"] != rows["024"]["spec"])
        fixture = HERE.parents[1] / "contracts" / "fixtures" / "provincial"
        for i, sample, index in (("002", "t1-course", 1), ("008", "t2-unit-price", 0)):
            offer = json.loads((fixture / f"{sample}.json").read_text(encoding="utf-8"))["offers"][index]
            self.assertIn(offer["sources"][0]["quote"], (HERE / "pages" / f"{i}.txt").read_text(encoding="utf-8"))


if __name__ == "__main__":
    unittest.main()
