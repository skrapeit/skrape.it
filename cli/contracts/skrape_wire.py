"""Validate v1 records offline using the checked-in JSON Schema registry."""

import json
from hashlib import sha256
from pathlib import Path

from jsonschema import Draft202012Validator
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
    check_response({"results": results, "summary": summary}, sources)


def check_response(response, sources):
    SCHEMA["response"].validate(response)
    results, summary = response["results"], response["summary"]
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
