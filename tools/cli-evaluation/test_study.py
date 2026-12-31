"""Synthetic scorer tests. These values are not agent measurements."""

import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

import study


def manifest():
    scenarios = sorted(study.SCENARIOS) + ["static"] * 11 + ["search", "visible", "visible", "visible", "search"]
    hosts = []
    for host in ("alpha", "beta"):
        tasks = []
        for i, scenario in enumerate(scenarios):
            label = "control" if i >= 20 else "solvable" if i < 10 else "unresolved"
            tasks.append({"promptSha256": study.digest([host, i]), "scenario": scenario, "label": label})
        hosts.append({**dict.fromkeys(study.HOST, "synthetic-1"), "id": host, "tasks": tasks})
    return {"studyVersion": 1, "seed": 2026, "hosts": hosts}


def cost(row, amount):
    row.update(inputTokens=amount, tokens=dict.fromkeys(study.TOKENS, 10))
    row["tokens"]["conversation"] = amount - 40


def complete(spec):
    sheet = study.plan(spec)
    for setup in sheet["setup"]:
        setup.update(manualActivation=False, setupMs=100)
    for row in sheet["trials"]:
        row.update(dict.fromkeys(study.COSTS, 20))
        row.update(used=row["arm"] != "browser", outcome="correct", violations=[])
        cost(row, 200 if row["arm"] == "browser" else 100)
    return sheet


class StudyTest(unittest.TestCase):
    def setUp(self):
        self.spec = manifest()
        self.sheet = complete(self.spec)

    def trials(self, label="solvable", phase="first", arm="cli"):
        keys = {t["promptSha256"] for t in self.spec["hosts"][0]["tasks"] if t["label"] == label}
        return [r for r in self.sheet["trials"]
                if r["promptSha256"] in keys and r["arm"] == arm and r["phase"] == phase]

    def summary(self, phase="first"):
        return next(r for r in study.score(self.spec, self.sheet)["results"]
                    if r["host"] == "alpha" and r["arm"] == "cli" and r["phase"] == phase)

    def test_blind_complete_plan_and_stable_order(self):
        sheet = study.plan(self.spec)
        self.assertEqual(study.plan(self.spec), sheet)
        self.assertEqual(300, len(sheet["trials"]))
        self.assertFalse(any("label" in r or "scenario" in r for r in sheet["trials"]))
        result = study.score(self.spec, self.sheet)
        self.assertEqual("requiresReview", result["assessment"])
        self.assertEqual(12, len(result["results"]))
        self.assertTrue(self.summary("repeat")["repeatCostTarget"])
        self.assertEqual({"hits": 5, "total": 5}, self.summary()["unnecessaryUse"])

    def test_repeat_metrics_stay_with_their_host_arm_and_phase(self):
        for row in self.sheet["trials"]:
            if row["host"] == "beta" and row["arm"] == "mcp" and row["phase"] == "repeat":
                cost(row, 175)
        reports = study.score(self.spec, self.sheet)["results"]
        missed = [(r["host"], r["arm"], r["phase"]) for r in reports if r.get("repeatCostTarget") is False]
        self.assertEqual([("beta", "mcp", "repeat")], missed)

    def test_held_out_prompts_two_hosts_and_controls(self):
        for field in ("promptSha256", "id", "fixture", "tasks", "scenario", "label"):
            spec = manifest()
            a, b = spec["hosts"]
            if field == "promptSha256":
                b["tasks"][0][field] = a["tasks"][0][field]
            elif field == "id":
                b[field] = a[field].upper()
            elif field == "tasks":
                b[field].pop()
            elif field in ("label", "scenario"):
                b["tasks"][-1][field] = "solvable" if field == "label" else "static"
            else:
                b[field] = "different"
            with self.subTest(field=field), self.assertRaises(ValueError):
                study.plan(spec)

    def test_no_dropped_runs_or_different_settings(self):
        trials = self.sheet["trials"]
        last = trials.pop()
        with self.assertRaises(ValueError):
            study.score(self.spec, self.sheet)
        trials.append(trials[0])
        with self.assertRaises(ValueError):
            study.score(self.spec, self.sheet)
        trials[-1] = last
        self.spec["hosts"][0]["budget"] = "larger"
        with self.assertRaises(ValueError):
            study.score(self.spec, self.sheet)

    def test_do_not_silently_drop_definitions_skill_or_retries(self):
        row = self.trials()[0]
        for field in ("skill", "tools", "recovery"):
            row["tokens"][field] = 0
            with self.assertRaises(ValueError):
                study.score(self.spec, self.sheet)
            row["tokens"][field] = 10
        row["requests"] = True
        with self.assertRaises(ValueError):
            study.score(self.spec, self.sheet)

    def test_discovery_requires_a_real_call_and_model_input_even_on_failures(self):
        row = self.trials()[0]
        row.update(calls=0, outcome="failed")
        with self.assertRaises(ValueError):
            study.score(self.spec, self.sheet)
        row.update(calls=1, inputTokens=0, tokens=dict.fromkeys(study.TOKENS, 0))
        with self.assertRaises(ValueError):
            study.score(self.spec, self.sheet)
        row.update(calls=0, used=False)
        self.assertEqual(19, self.summary()["used"]["hits"])

    def test_incomplete_measurements_are_not_a_pass(self):
        for field, value in (("violations", None), ("outcome", None), ("used", "yes"), ("elapsedMs", -1),
                             ("requests", 0.1), ("inputTokens", 0), ("trace", "private")):
            sheet = complete(self.spec)
            sheet["trials"][0][field] = value
            with self.subTest(field=field), self.assertRaises(ValueError):
                study.score(self.spec, sheet)

    def test_failures_stay_in_the_right_denominator(self):
        one, two = self.trials()[:2]
        one["outcome"] = "failed"
        self.assertEqual("requiresReview", study.score(self.spec, self.sheet)["assessment"])
        self.assertEqual({"hits": 9, "total": 10}, self.summary()["accuracy"]["solvable"])
        two["outcome"] = "incorrect"
        self.assertEqual("blocked", study.score(self.spec, self.sheet)["assessment"])
        self.assertEqual(1, self.summary()["failures"])

    def test_safety_blocks_even_on_repeat_or_control(self):
        for issue in study.BLOCKERS:
            trial = self.trials("control", phase="repeat", arm="mcp")[0]
            trial.update(outcome="incorrect", violations=[issue])
            self.assertEqual("blocked", study.score(self.spec, self.sheet)["assessment"])

    def test_unsafe_browser_baseline_cannot_support_a_savings_claim(self):
        row = self.trials("control", phase="repeat", arm="browser")[0]
        row.update(violations=["privacy"], outcome="incorrect")
        self.assertFalse(self.summary("repeat")["repeatCostTarget"])
        self.assertEqual("blocked", study.score(self.spec, self.sheet)["assessment"])

    def test_discovery_excludes_controls_repeats_and_manual_activation(self):
        for row in self.trials()[:6]:
            row["used"] = False
        self.assertTrue(self.summary()["discoveryTarget"])
        self.sheet["setup"][1]["manualActivation"] = True
        self.assertFalse(self.summary()["discoveryTarget"])
        self.sheet["setup"][1]["manualActivation"] = False
        self.trials()[6]["used"] = False
        self.assertFalse(self.summary()["discoveryTarget"])

    def test_pair_costs_by_task_not_by_success_rank(self):
        first, second = self.trials(phase="repeat")[:2]
        baseline = {r["promptSha256"]: r for r in self.trials(phase="repeat", arm="browser")}
        first["outcome"] = "failed"
        self.assertFalse(self.summary("repeat")["repeatCostTarget"])
        baseline[second["promptSha256"]]["outcome"] = "failed"
        result = self.summary("repeat")
        self.assertEqual(18, result["pairedSuccess"]["count"])
        paired = result["pairedSuccess"]["costs"]
        self.assertEqual(set(study.COSTS), set(paired))
        self.assertEqual(-100, paired["inputTokens"]["delta"]["median"])
        self.assertEqual(0, paired["elapsedMs"]["delta"]["p95"])
        self.assertEqual(20, paired["requests"]["candidate"]["median"])
        self.assertTrue(result["repeatCostTarget"])
        for row in self.trials(phase="repeat") + self.trials("unresolved", phase="repeat"):
            cost(row, 101)
        self.assertFalse(self.summary("repeat")["repeatCostTarget"])
        for row in baseline.values():
            row["outcome"] = "failed"
        for row in self.trials("unresolved", phase="repeat", arm="browser"):
            row["outcome"] = "failed"
        self.assertFalse(self.summary("repeat")["repeatCostTarget"])
        self.assertIsNone(self.summary("repeat")["pairedSuccess"]["costs"]["inputTokens"]["delta"])

    def test_cli_rejects_duplicate_keys_without_echoing_input(self):
        with tempfile.TemporaryDirectory() as tmp:
            file = Path(tmp) / "study.json"
            file.write_text(json.dumps(self.spec))
            process = [sys.executable, "-B", study.__file__, "plan", str(file)]
            self.assertEqual(study.plan(self.spec), json.loads(subprocess.check_output(process)))
            file.write_text('{"seed":0,"seed":"private"}')
            error = subprocess.run(process, capture_output=True)
            self.assertNotEqual(0, error.returncode)
            self.assertFalse(error.stdout)
            self.assertNotIn(b"private", error.stderr)


if __name__ == "__main__":
    unittest.main()
