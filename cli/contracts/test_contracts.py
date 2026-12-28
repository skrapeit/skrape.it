"""Conformance fixtures only. No fetching, HTML evaluation or plan execution."""

import json
import unittest
from hashlib import sha256
from pathlib import Path

from jsonschema import Draft202012Validator, ValidationError
from referencing import Registry, Resource


V1 = Path(__file__).parent / "v1"
EXAMPLES = V1 / "examples"


def decode(text):
    def unique_members(pairs):
        result = dict(pairs)
        if len(result) != len(pairs):
            raise ValueError("duplicate member")
        return result

    def reject_constant(value):
        raise ValueError(f"invalid JSON number {value}")

    return json.loads(text, object_pairs_hook=unique_members, parse_constant=reject_constant)


def read(path):
    return decode(path.read_text(encoding="utf-8"))


def digest(path):
    return sha256(path.read_bytes()).hexdigest()


def validators():
    # Resolve relative references from the checkout. No network retriever.
    schemas = {p.name.split(".")[0]: read(p) for p in V1.glob("*.schema.json")}
    for schema in schemas.values():
        Draft202012Validator.check_schema(schema)
    registry = Registry().with_resources(
        (s["$id"], Resource.from_contents(s)) for s in schemas.values()
    )
    return {name: Draft202012Validator(s, registry=registry) for name, s in schemas.items()}


SCHEMA = validators()


def unique(items, key):
    ids = [item[key] for item in items]
    if len(set(ids)) != len(ids):
        raise ValueError(f"duplicate {key}")
    return ids


def check_stream(records, sources):
    """Check relationships between records that JSON Schema cannot express."""
    if not records or records[-1].get("kind") != "summary":
        raise ValueError("incomplete stream")
    *results, summary = records
    SCHEMA["response"].validate({"results": results, "summary": summary})
    if unique(results, "source") != sources:
        raise ValueError("source order")
    for result in results:
        if result["run"] != summary["run"]:
            raise ValueError("run mismatch")
        if any(d["source"] != result["source"] for d in result["diagnostics"]):
            raise ValueError("diagnostic source")
        for ref in unique(result["evidence"], "id"):
            if ref.split("/")[0] != result["source"]:
                raise ValueError("evidence source")
    unresolved = sum(r["status"] == "needs_review" for r in results)
    failed = sum(r["status"] == "failed" for r in results)
    partial = any(r["coverage"] == "partial" for r in results)
    expected = {
        "total": len(results),
        "unresolved": unresolved,
        "failed": failed,
        "coverage": "partial" if partial else "complete",
        "exit": 4 if failed == len(results) else 3 if failed or unresolved else 0,
    }
    if any(summary[k] != value for k, value in expected.items()):
        raise ValueError("incorrect summary")


class Contracts(unittest.TestCase):
    def setUp(self):
        self.job = read(EXAMPLES / "job.json")
        self.sources = unique(self.job["sources"], "id")
        self.recipe = read(EXAMPLES / "offer.json")
        data = (EXAMPLES / "results.jsonl").read_bytes()
        self.assertTrue(data.endswith(b"\n"))
        self.records = [decode(line) for line in data.decode("utf-8").split("\n")[:-1]]
        *self.results, self.summary = self.records

    def test_studio_profile_rejects_lossy_mappings(self):
        from studio_profile import Unsupported, to_local, to_studio

        request = read(V1.parent / "studio" / "request.json")
        binding = to_local(request)
        SCHEMA["recipe"].validate(binding["recipe"])
        self.assertEqual(request, to_studio(binding))
        for field, change in [("css", "h2"), ("attr", "href"), ("attr", ""), ("attr", "data-total"),
                              ("key", "price"), ("key", "not.portable")]:
            altered = read(V1.parent / "studio" / "request.json")
            altered["fields"][0][field] = change
            with self.assertRaises(Unsupported) as failure:
                to_local(altered)
            index = 1 if change == "price" else 0
            self.assertEqual(f"/fields/{index}/{field}", failure.exception.pointer)
        valid = "data-" + "x" * 123
        maximum = request | {"selector": f"article[{valid}]", "fields": [{"key": "x", "css": "", "attr": valid}]}
        local = to_local(maximum)
        SCHEMA["recipe"].validate(local["recipe"])
        self.assertEqual(maximum, to_studio(local))
        for rule, convert, data in [(maximum, to_local, maximum), (local["recipe"], to_studio, local)]:
            rule["selector"] = f"article[{valid}x]"
            rule["fields"][0]["attr"] = valid + "x"
            with self.assertRaises(Unsupported) as failure:
                convert(data)
            self.assertEqual("/fields/0/attr", failure.exception.pointer)
        for key, value in [("type", "uint"), ("expect", "many"), ("expect", "optional")]:
            edited = to_local(request)
            edited["recipe"]["fields"][0][key] = value
            with self.assertRaises(Unsupported) as failure:
                to_studio(edited)
            self.assertEqual("/fields/0/" + key, failure.exception.pointer)
        for extra in [{"selector": "article:first"}, {"url": "https://private@shop.example/items"},
                      {"mode": "browser"}, {"schedule": 60}, {"fields": request["fields"] * 6}]:
            with self.assertRaises(Unsupported):
                to_local(request | extra)
        with self.assertRaises(Unsupported):
            to_studio(binding | {"recipe": binding["recipe"] | {"expectRows": 1}})
        with self.assertRaises(Unsupported):
            to_studio(binding | {"profile": "next"})

    def test_studio_profile_requires_complete_equal_results(self):
        from studio_profile import Unsupported, to_local, verify

        binding = to_local(read(V1.parent / "studio" / "request.json"))
        valid = read(V1.parent / "studio" / "result.json")
        local = {"resultVersion": 1, "kind": "source", "run": "run", "source": "input",
                 "rows": valid["rows"], "status": "ok", "coverage": "complete", "diagnostics": [],
                 "evidence": [], "evidenceTruncated": False}
        self.assertEqual(3, verify(binding, local, valid)["verifiedRows"])
        self.assertEqual(3, verify(binding, local, valid | {"elapsed": 0})["verifiedRows"])
        for bad in [{"kind": "summary"}, {"extra": True}, {"resultVersion": 2}]:
            with self.assertRaises(Unsupported):
                verify(binding, local | bad, valid)
        with self.assertRaises(Unsupported):
            verify(binding, local, {"rows": valid["rows"]})
        for bad in [{"elapsed": -1}, {"elapsed": False}, {"truncated": True}, {"rows": list(reversed(valid["rows"]))}, {"rows": []}]:
            with self.assertRaises(Unsupported):
                verify(binding, local, valid | bad)
        with self.assertRaises(Unsupported):
            verify(binding, local | {"coverage": "partial"}, valid)
        for rows in [[{"sku": "a", "price": "1"}] * 101, [{"sku": "🐈" * 751, "price": "1"}],
                     [{"sku": "a", "price": "1" * 1500}] * 100, [{"sku": None, "price": "1"}]]:
            with self.assertRaises(Unsupported):
                verify(binding, local | {"rows": rows}, valid | {"rows": rows})

    def test_public_capture_has_redacted_urls_and_a_bounded_identity(self):
        capture = {
            "requestedUrl": "https://shop.example/start", "finalUrl": "https://shop.example/product",
            "requests": 3, "status": 200, "encoding": "UTF-8", "capturedAt": "2026-01-01T10:00:00Z",
            "sha256": sha256((EXAMPLES / "a.html").read_bytes()).hexdigest(),
        }
        schema = SCHEMA["result"]
        record = self.results[0] | {"capture": capture}
        schema.validate(record)
        for invalid in ({"finalUrl": "https://site.example/item?key=secret"},
                        {"requestedUrl": "https://user@site.example/"}, {"requests": 6},
                        {"sha256": None}, {"reason": "TRANSPORT"}, {"cookies": []}):
            self.assertFalse(schema.is_valid(record | {"capture": capture | invalid}))

    def test_strict_json_before_schema_validation(self):
        for text in ('{"source":"A","source":"B"}', '{"rows":[{"price":1,"price":2}]}',
                     '{"price":NaN}', '{"price":Infinity}'):
            with self.subTest(text=text), self.assertRaises(ValueError):
                decode(text)

    def test_action_failures_distinguish_rejected_and_uncertain_steps(self):
        diagnostic = SCHEMA["diagnostic"]
        step = {"diagnosticVersion": 1, "phase": "run", "source": "B", "retryable": False}
        rejected = step | {"code": "ACTION_TARGET_COUNT"}
        for count in (0, 2):
            diagnostic.validate(rejected | {"step": 2, "matched": count})
        self.assertFalse(diagnostic.is_valid(rejected | {"matched": 0}))
        self.assertFalse(diagnostic.is_valid(rejected | {"step": 2}))
        self.assertFalse(diagnostic.is_valid(rejected | {"step": 2, "matched": 1}))
        for code in ("ACTION_UNCERTAIN", "WAIT_TIMEOUT"):
            failed = step | {"code": code, "step": 3}
            diagnostic.validate(failed)
            self.assertFalse(diagnostic.is_valid(step | {"code": code}))
            self.assertFalse(diagnostic.is_valid(failed | {"retryable": True}))

    def test_examples(self):
        SCHEMA["recipe"].validate(self.recipe)
        SCHEMA["recipe"].validate(read(EXAMPLES / "integer-count.json"))
        unique(self.recipe["fields"], "key")
        SCHEMA["job"].validate(self.job)
        SCHEMA["diagnostic"].validate(read(EXAMPLES / "diagnostic.json"))
        SCHEMA["plan"].validate(read(EXAMPLES / "plan.json"))
        check_stream(self.records, self.sources)

    def test_negative_examples(self):
        invalid = {p.stem: read(p) for p in (V1 / "invalid").glob("*.json")}
        self.assertEqual(set(SCHEMA) - {"common"}, set(invalid))
        for name, example in invalid.items():
            with self.subTest(name=name), self.assertRaises(ValidationError):
                SCHEMA[name].validate(example)

    def test_preflight_boundaries(self):
        source = self.job["sources"][0]
        for extra in ({"input": "tab"}, {"plan": "plan.json"}, {"allowNetwork": True}):
            self.assertFalse(SCHEMA["job"].is_valid(self.job | {"sources": [source | extra]}))
        live = {"id": "B", "input": "tab", "plan": "plan.json", "recipe": "offer.json"}
        SCHEMA["job"].validate(self.job | {"sources": [live]})
        plan = read(EXAMPLES / "plan.json")
        plan["steps"][0] = {"type": "fill", "selector": "#postcode", "value": "01067"}
        self.assertFalse(SCHEMA["plan"].is_valid(plan))
        for extra in ({"recipeVersion": 2}, {"url": "https://a.example"}, {"script": ""}):
            self.assertFalse(SCHEMA["recipe"].is_valid(self.recipe | extra))
        fields = self.recipe["fields"]
        with self.assertRaisesRegex(ValueError, "duplicate key"):
            unique([*fields, fields[0] | {"css": "aside"}], "key")
        with self.assertRaisesRegex(ValueError, "duplicate id"):
            unique([source, source | {"file": "d.html"}], "id")

    def test_selector_and_conversion_subset(self):
        field = {"key": "link", "css": "a", "attr": "href", "type": "url", "expect": "optional"}
        recipe = self.recipe | {"fields": [field], "expectRows": "many"}
        SCHEMA["recipe"].validate(recipe)
        for extra in ({"attr": ""}, {"css": " "}, {"type": "float"}, {"expect": "first"}):
            self.assertFalse(SCHEMA["recipe"].is_valid(recipe | {"fields": [field | extra]}))
        labels = {"key": "labels", "css": ".label", "expect": "many"}
        SCHEMA["recipe"].validate(recipe | {"fields": [field, labels]})
        rows = [{"link": None, "labels": ["", "B"]}, {"link": "https://a.example", "labels": []}]
        SCHEMA["result"].validate(self.results[0] | {"rows": rows, "evidence": []})

    def test_offer_outcomes_and_references(self):
        a, d, missing = self.results
        self.assertEqual(a["rows"], [{"variant": "NX1-256-BK", "price": 49900}])
        self.assertEqual([r["status"] for r in self.results], ["ok", "needs_review", "needs_review"])
        self.assertEqual(self.summary["coverage"], "complete")
        self.assertEqual(self.summary["exit"], 3)
        self.assertEqual(d["diagnostics"][0]["code"], "FIELD_COUNT")
        self.assertEqual(d["diagnostics"][0]["matched"], 2)
        self.assertEqual(missing["diagnostics"][0]["code"], "MISSING_ATTRIBUTE")
        self.assertEqual(missing["diagnostics"][0]["matched"], 1)
        for result in (d, missing):
            self.assertNotIn("price", result["rows"][0])
        self.assertEqual([(e["id"], e["raw"]) for e in d["evidence"][1:]],
                         [("D/1/price/1", "46900"), ("D/1/price/2", "51900")])
        for result in self.results:
            for ref in result["evidence"]:
                _, row, key, candidate = ref["id"].split("/")
                rule = self.recipe["fields"][int(ref["rule"].split("/")[-1])]
                self.assertEqual(key, rule["key"])
                self.assertEqual(rule.get("type", "string"), ref["conversion"])
                self.assertLessEqual(int(row), len(result["rows"]))
                self.assertLessEqual(int(candidate), ref["matched"])

    def test_bounded_evidence(self):
        first = self.results[0]
        evidence = first["evidence"][0]
        for length, accepted in ((127, True), (128, True), (129, False)):
            self.assertEqual(SCHEMA["evidence"].is_valid(evidence | {"raw": "a" * length}), accepted)
        refs = [evidence | {"id": f"A/{i}/variant/1"} for i in range(1, 18)]
        truncated = first | {"rows": first["rows"] * 17, "evidence": refs[:16], "evidenceTruncated": True}
        self.assertFalse(SCHEMA["result"].is_valid(truncated))
        page = truncated | {"continuation": "more"}
        SCHEMA["result"].validate(page)
        self.assertFalse(SCHEMA["result"].is_valid(page | {"evidence": refs}))

    def test_reject_incomplete_reordered_or_miscounted_streams(self):
        a, d, m = self.results
        for broken in ([], self.results, [a, d, self.summary], [d, a, m, self.summary],
                       [a, a, m, self.summary], [a | {"run": "r2"}, d, m, self.summary],
                       [a, d, m, self.summary | {"unresolved": 1}]):
            with self.subTest(records=len(broken)), self.assertRaises(ValueError):
                check_stream(broken, self.sources)

    def test_interrupted_evaluation_cannot_claim_complete_coverage(self):
        a, d, m = self.results
        for reason in ({"code": "LIMIT_REACHED"}, {"code": "INCOMPLETE_INPUT"},
                       {"code": "ACQUISITION_FAILED"}, {"code": "ACTION_UNCERTAIN", "step": 2},
                       {"code": "ACTION_TARGET_COUNT", "matched": 0, "step": 1},
                       {"code": "WAIT_TIMEOUT", "step": 3}):
            with self.subTest(reason=reason):
                cause = {"diagnosticVersion": 1, "phase": "run", "source": "D",
                         **reason, "retryable": False}
                stopped = d | {"diagnostics": [*d["diagnostics"], cause]}
                with self.assertRaises(ValidationError):
                    check_stream([a, stopped, m, self.summary], self.sources)
                partial = stopped | {"coverage": "partial"}
                with self.assertRaisesRegex(ValueError, "incorrect summary"):
                    check_stream([a, partial, m, self.summary], self.sources)
                check_stream([a, partial, m, self.summary | {"coverage": "partial"}], self.sources)

    def test_complete_mixed_and_failed_batches(self):
        a, d, _ = self.results
        complete = self.summary | {"total": 1, "unresolved": 0, "exit": 0}
        check_stream([a, complete], ["A"])
        error = {"diagnosticVersion": 1, "phase": "run", "source": "D",
                 "code": "ACQUISITION_FAILED", "retryable": False}
        failed = d | {"status": "failed", "coverage": "partial", "rows": [],
                      "diagnostics": [error], "evidence": []}
        partial = complete | {"failed": 1, "coverage": "partial"}
        check_stream([a, failed, partial | {"total": 2, "exit": 3}], ["A", "D"])
        check_stream([failed, partial | {"exit": 4}], ["D"])

    def test_offline_manifest_matches_exact_files(self):
        saved = read(EXAMPLES / "saved-run.json")
        SCHEMA["saved-run"].validate(saved)
        SCHEMA["job"].validate(self.job)
        self.assertEqual(saved["run"], self.summary["run"])
        self.assertEqual(saved["jobSha256"], digest(EXAMPLES / "job.json"))
        self.assertEqual(saved["resultSha256"], digest(EXAMPLES / "results.jsonl"))
        self.assertEqual(unique(saved["sources"], "source"), self.sources)
        for record, source in zip(saved["sources"], self.job["sources"], strict=True):
            self.assertEqual(record["inputSha256"], digest(EXAMPLES / source["file"]))
            self.assertEqual(record["recipeSha256"], digest(EXAMPLES / source["recipe"]))


if __name__ == "__main__":
    unittest.main()
