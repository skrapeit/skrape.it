import unittest
from unittest.mock import patch

import retry_macos as retry


class RetryMacosTest(unittest.TestCase):
    def setUp(self):
        # Shape of a hosted allocation failure from Native contracts, run 52549183486.
        self.run = dict(id=1, workflow_id=7, event="pull_request", run_attempt=1,
                        status="completed", conclusion="failure", path=".github/workflows/native-contracts.yml",
                        head_repository={"full_name": retry.REPO}, head_branch="feat/467", head_sha="abc",
                        pull_requests=[{"number": 515}])
        self.job = dict(id=12, name="contracts", status="completed", conclusion="cancelled",
                        runner_id=0, runner_name="", steps=[], labels=["macos-26"])
        self.pr = dict(state="open", base={"ref": "master"},
                       head=dict(repo={"full_name": retry.REPO}, ref="feat/467", sha="abc"))
        self.latest = dict(id=1, run_attempt=1, status="completed")
        self.annotations = [
            dict(annotation_level="failure", message=retry.NOT_ACQUIRED),
            dict(annotation_level="notice", message="Due to capacity constraints ..."),
        ]
        self.jobs = [self.job, {"conclusion": "skipped"}, {"conclusion": "success"}]
        self.responses = {
            "actions/runs/1": self.run,
            "actions/runs/1/jobs?per_page=100": dict(total_count=3, jobs=self.jobs),
            "check-runs/12/annotations?per_page=100": self.annotations,
            "pulls/515": self.pr,
            "actions/workflows/7/runs?event=pull_request&branch=feat%2F467&per_page=1": {
                "workflow_runs": [self.latest],
            },
        }
        mock = patch.object(retry, "get", side_effect=self.responses.__getitem__)
        mock.start()
        self.addCleanup(mock.stop)

    def test_selects_only_unassigned_mac(self):
        self.assertEqual(12, retry.retryable_job(1))
        self.run["path"] = ".github/workflows/build.yml"
        self.job["name"] = "staged_publications"
        self.assertEqual(12, retry.retryable_job(1))

    def test_no_retry_for_unrelated_stale_or_already_restarted_runs(self):
        for item, changes in [
            (self.run, dict(event="push", path=".github/workflows/release.yml", conclusion="cancelled",
                            head_repository={"full_name": "other/repo"}, run_attempt=2, pull_requests=[])),
            (self.pr, dict(state="closed", base={"ref": "elsewhere"})),
            (self.pr["head"], dict(repo={"full_name": "other/repo"}, sha="newer", ref="another")),
            (self.latest, dict(id=2, run_attempt=2, status="queued")),
        ]:
            self.reject_each(item, changes)

    def test_no_retry_for_started_jobs_timeouts_or_other_failures(self):
        self.reject_each(self.job, dict(name="other", labels=["ubuntu-latest"], runner_id=42,
                                        runner_name="runner", steps=[{"name": "Run tests"}],
                                        conclusion="timed_out", status="queued"))
        self.reject_each(self.jobs[1], dict(conclusion="failure"))
        self.reject_each(self.responses["actions/runs/1/jobs?per_page=100"], dict(total_count=101))
        self.reject_each(self.annotations[0], dict(annotation_level="notice", message="Cancelled by user"))
        self.annotations.append(dict(annotation_level="failure", message="Tests failed"))
        self.assertIsNone(retry.retryable_job(1))

    def test_require_the_exact_artifact_for_dependants(self):
        for workflow, job, name in [
            ("build", "published_consumer (ios)", "staged-maven-repository"),
            ("cli-native", "offline (macos-26)", "probe-macos-26"),
            ("cli-native", "build (macos-26, macosArm64, MacosArm64)", "probe-ubuntu-24.04"),
        ]:
            with self.subTest(job=job):
                self.run["path"] = f".github/workflows/{workflow}.yml"
                self.job["name"] = job
                artifact = dict(name=name, expired=False, size_in_bytes=8, workflow_run=self.run)
                data = dict(total_count=1, artifacts=[artifact])
                self.responses[f"actions/runs/1/artifacts?name={name}"] = data
                self.assertEqual(12, retry.retryable_job(1))
                self.reject_each(data, dict(total_count=0))
                self.reject_each(artifact, dict(expired=True, size_in_bytes=0, name="other",
                                                workflow_run={"id": 1, "head_sha": "stale"}))

    def reject_each(self, item, changes):
        for key, value in changes.items():
            with self.subTest(key=key, value=value), patch.dict(item, {key: value}):
                self.assertIsNone(retry.retryable_job(1))


if __name__ == "__main__":
    unittest.main()
