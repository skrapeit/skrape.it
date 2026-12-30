"""Retry only an unassigned hosted Mac job on the current PR head."""

import json
import os
import subprocess
from urllib.parse import quote

REPO = "skrapeit/skrape.it"
NOT_ACQUIRED = "The job was not acquired by Runner of type hosted even after multiple attempts"
# A rerun includes dependants. The Linux probe must still exist when both offline jobs restart.
JOBS = {
    ".github/workflows/build.yml": {
        "staged_publications": None,
        "published_consumer (ios)": "staged-maven-repository",
    },
    ".github/workflows/native-contracts.yml": {"contracts": None},
    ".github/workflows/cli-native.yml": {
        "build (macos-26, macosArm64, MacosArm64)": "probe-ubuntu-24.04",
        "offline (macos-26)": "probe-macos-26",
    },
    ".github/workflows/cli-preview.yml": {"package (macos-26, macosArm64, MacosArm64)": None},
}


def get(path):
    return json.loads(subprocess.check_output(["gh", "api", f"repos/{REPO}/{path}"]))


def artifact_available(run, name):
    data = get(f"actions/runs/{run['id']}/artifacts?name={name}")
    if data["total_count"] != 1:
        return False
    artifact = data["artifacts"][0]
    return (
        artifact["name"] == name and not artifact["expired"] and artifact["size_in_bytes"] > 0
        and artifact["workflow_run"]["id"] == run["id"]
        and artifact["workflow_run"]["head_sha"] == run["head_sha"]
    )


def retryable_job(run_id):
    run = get(f"actions/runs/{run_id}")
    if (
        run["event"] != "pull_request" or run["path"] not in JOBS
        or run["head_repository"]["full_name"] != REPO or len(run["pull_requests"]) != 1
        or run["run_attempt"] != 1 or run["status"] != "completed" or run["conclusion"] != "failure"
    ):
        return None

    data = get(f"actions/runs/{run_id}/jobs?per_page=100")
    jobs = data["jobs"]
    failed = [j for j in jobs if j["conclusion"] not in ("success", "skipped")]
    if data["total_count"] != len(jobs) or len(failed) != 1:
        return None
    job = failed[0]
    allowed = JOBS[run["path"]]
    # GitHub reports the run as failed but cancels the job before running any steps.
    if (
        job["name"] not in allowed or job["labels"] != ["macos-26"]
        or job["status"] != "completed" or job["conclusion"] != "cancelled"
        or job["runner_id"] or job["runner_name"] or job["steps"] != []
    ):
        return None

    annotations = get(f"check-runs/{job['id']}/annotations?per_page=100")
    errors = [a["message"] for a in annotations if a["annotation_level"] == "failure"]
    if len(annotations) >= 100 or errors != [NOT_ACQUIRED]:
        return None
    required = allowed[job["name"]]
    if required and not artifact_available(run, required):
        return None

    pr = get(f"pulls/{run['pull_requests'][0]['number']}")
    if (
        pr["state"] != "open" or pr["base"]["ref"] != "master" or not pr["head"]["repo"]
        or pr["head"]["repo"]["full_name"] != REPO or pr["head"]["sha"] != run["head_sha"]
        or pr["head"]["ref"] != run["head_branch"]
    ):
        return None
    # A newer run or a manual retry may already exist, even for the same SHA.
    branch = quote(run["head_branch"], safe="")
    latest = get(f"actions/workflows/{run['workflow_id']}/runs?event=pull_request&branch={branch}&per_page=1")
    runs = latest["workflow_runs"]
    if not runs or runs[0]["id"] != run_id or runs[0]["run_attempt"] != 1 or runs[0]["status"] != "completed":
        return None
    return job["id"]


if __name__ == "__main__":
    run_id = int(os.environ["RUN_ID"])
    job_id = retryable_job(run_id)
    if job_id is None:
        print(f"Run {run_id} does not qualify for an automatic retry.")
    else:
        print(f"Retrying unassigned macOS job {job_id} in run {run_id} and its dependants.")
        subprocess.run(["gh", "api", "--method", "POST", f"repos/{REPO}/actions/jobs/{job_id}/rerun"], check=True)
