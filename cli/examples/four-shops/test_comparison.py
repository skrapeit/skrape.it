"""Exercise the same standalone CLI artifact as a host or agent would."""

import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

from jsonschema import ValidationError

from compare import FIXTURES, cents, compare, decide, validate


BINARY = Path(os.environ["SKRAPE"]).resolve()


class Comparison(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory(prefix="nova x1 ")
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name).resolve()
        self.pages = self.root / "pages"
        shutil.copytree(FIXTURES, self.pages)
        self.job = self.pages / "job.json"
        self.saved = self.root / "saved"

    def change(self, name, old, new):
        path = self.pages / name
        text = path.read_text()
        self.assertIn(old, text)
        path.write_text(text.replace(old, new))

    def invoke(self, *args, status):
        result = subprocess.run(
            [sys.executable, Path(__file__).with_name("compare.py").resolve(),
             "--binary", BINARY, *args], cwd=self.root, timeout=40, capture_output=True,
        )
        self.assertEqual(status, result.returncode, result.stderr)
        if status == 2:
            self.assertEqual(b"", result.stdout)
            self.assertTrue(result.stderr)
            return
        self.assertEqual(b"", result.stderr)
        return json.loads(result.stdout)

    def test_exact_delivered_prices_and_field_provenance(self):
        report = self.invoke("--save", self.saved, status=3)
        self.assertEqual(["A"], report["cheapestConfirmed"])
        a, b, c, d = report["offers"]
        self.assertEqual(["499.00", "501.90"], [a["deliveredEUR"], b["deliveredEUR"]])
        self.assertEqual("excluded", c["decision"])
        self.assertEqual("variant", c["reason"])
        self.assertEqual("C128", c["rows"][0]["variant"])
        self.assertEqual("unresolved", d["decision"])
        self.assertEqual("price-count", d["reason"])
        self.assertEqual(["469.00", "519.00"], d["rows"][0]["prices"])
        self.assertIn("D/1/prices/2", d["evidence"])
        self.assertNotIn("deliveredEUR", d)
        records = [json.loads(line) for line in (self.saved / "results.jsonl").read_text().splitlines()]
        for item, record in zip(report["offers"], records):
            self.assertEqual(report["run"], record["run"])
            self.assertEqual(item["evidence"], [ref["id"] for ref in record["evidence"]])
            self.assertIn(item["source"] + "/1/delivery/1", item["evidence"])
            self.assertIn(item["source"] + "/1/variant/1", item["evidence"])
        records[0]["evidence"].pop()
        self.assertEqual("unresolved", decide(records[0])["decision"])
        self.assertEqual(report, self.invoke("--replay", self.saved, status=3))
        (self.saved / "page-0.html").write_text("<p>different</p>")
        self.invoke("--replay", self.saved, status=2)

    def test_reject_inconsistent_reports_and_changed_policy(self):
        compare(BINARY, self.job, save=self.saved)
        records = [json.loads(line) for line in (self.saved / "results.jsonl").read_text().splitlines()]
        response = {"summary": records[-1], "results": records[:-1]}
        data = json.dumps(response)
        validate(data, 0)
        for key, value in [("failed", 1), ("unresolved", 1), ("coverage", "partial"), ("exit", 4)]:
            changed = {"results": records[:-1], "summary": {**records[-1], key: value}}
            with self.assertRaises((ValueError, ValidationError)):
                validate(json.dumps(changed), changed["summary"]["exit"])
        with self.assertRaises(ValueError):
            validate(data.replace('"prices":', '"prices": [], "prices":'), 0)
        with self.assertRaises(ValidationError):
            validate(data.replace('"evidenceVersion": 1', '"evidenceVersion": 2'), 0)
        with self.assertRaises(ValidationError):
            validate(data.replace('"evidenceVersion":', '"extra": true, "evidenceVersion":'), 0)
        path = self.saved / "comparison.json"
        original = json.loads(path.read_text())
        for key, value in [("policyVersion", 2), ("policyVersion", True), ("extractionExit", False),
                           ("run", "another"), ("cheapestConfirmed", ["D"])]:
            path.write_text(json.dumps({**original, key: value}))
            self.invoke("--replay", self.saved, status=2)

    def test_recover_price_then_tie(self):
        self.change("job.json", '"d.html"', '"d-corrected.html"')
        fixed = self.invoke("--job", self.job, status=0)
        self.assertEqual(["D"], fixed["cheapestConfirmed"])
        self.assertEqual("473.90", fixed["offers"][3]["deliveredEUR"])
        self.change("a.html", "499.00", "473.90")
        self.assertEqual(["A", "D"], compare(BINARY, self.job)["cheapestConfirmed"])

    def test_raw_page_and_missing_input_cannot_win(self):
        self.change("job.json", "b-rendered.html", "b-raw.html")
        report = compare(BINARY, self.job)
        self.assertEqual(3, report["extractionExit"])
        self.assertEqual("unresolved", report["offers"][1]["decision"])
        self.assertEqual(["A"], report["cheapestConfirmed"])
        (self.pages / "a.html").unlink()
        report = self.invoke("--job", self.job, status=4)
        self.assertEqual([], report["cheapestConfirmed"])
        self.assertEqual("ACQUISITION_FAILED", report["offers"][0]["diagnostics"][0]["code"])

    def test_exclude_ineligible_or_noncomparable_offers(self):
        for field, initial, invalid in [
            ("region", "DE", "AT"), ("condition", "new", "used"),
            ("stock", "available", "backorder"), ("currency", "EUR", "USD"),
            ("quantity", "1", "2"), ("unit", "device", "bundle"),
            ("terms", "public-full", "members"), ("terms", "public-full", "installment"),
        ]:
            with self.subTest(field=field, value=invalid):
                shutil.copyfile(FIXTURES / "a.html", self.pages / "a.html")
                self.change("a.html", f'data-{field}="{initial}"', f'data-{field}="{invalid}"')
                report = compare(BINARY, self.job)
                self.assertEqual(["B"], report["cheapestConfirmed"])
                self.assertEqual(field, report["offers"][0]["reason"])
                self.assertEqual("excluded", report["offers"][0]["decision"])

    def test_exact_amounts_and_unknown_freight(self):
        for bad in ["-1", "0.001", "4,90", "1e2", "1\n", "１２", "1000000000", "", None, 2.5]:
            self.assertIsNone(cents(bad))
        self.assertEqual(30, cents("0.1") + cents("0.20"))
        self.assertEqual(0, cents("0"))
        self.change("a.html", ">0.00<", ">unknown<")
        report = compare(BINARY, self.job)
        self.assertEqual(["B"], report["cheapestConfirmed"])
        self.assertEqual("unresolved", report["offers"][0]["decision"])
        self.assertEqual("delivery", report["offers"][0]["reason"])
        self.change("a.html", 'class="shipping"', 'class="other"')
        self.assertEqual(["B"], compare(BINARY, self.job)["cheapestConfirmed"])

    def test_isolate_layout_rule_and_price_changes(self):
        original = compare(BINARY, self.job, save=self.saved)
        self.change("a.html", 'class="retail"', 'class="today"')
        layout = compare(BINARY, self.job, save=self.root / "layout")
        self.assertEqual("unresolved", layout["offers"][0]["decision"])
        self.assertNotIn("deliveredEUR", layout["offers"][0])
        self.change("a.json", ".retail", ".today")
        repaired = compare(BINARY, self.job, save=self.root / "repaired")
        self.assertEqual(original["offers"], repaired["offers"])
        self.change("a.html", "499.00", "520.00")
        current = compare(BINARY, self.job, save=self.root / "new-price")
        self.assertEqual(["B"], current["cheapestConfirmed"])
        self.assertEqual(original, compare(BINARY, replay=self.saved))

        def digests(folder):
            entry = json.loads((folder / "manifest.json").read_text())["sources"][0]
            return entry

        old, moved, fixed, new = map(digests, [
            self.saved, self.root / "layout", self.root / "repaired", self.root / "new-price",
        ])
        self.assertNotEqual(old["inputSha256"], moved["inputSha256"])
        self.assertEqual(old["recipeSha256"], moved["recipeSha256"])
        self.assertEqual(moved["inputSha256"], fixed["inputSha256"])
        self.assertNotEqual(moved["recipeSha256"], fixed["recipeSha256"])
        self.assertNotEqual(fixed["inputSha256"], new["inputSha256"])
        self.assertEqual(fixed["recipeSha256"], new["recipeSha256"])


if __name__ == "__main__":
    unittest.main()
