"""Local examples for the v1 Studio mapping profile. No URL access, credentials or uploads."""

import json
import re
import sys

from test_contracts import SCHEMA, decode

PROFILE = "studio-data-v1"
DATA = r"data-[a-z][a-z0-9-]*"
ROW = re.compile(r"(?:article|li|div|section|tr)(?:\[" + DATA + r"\])+")
URL = re.compile(r"https://(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}/[a-zA-Z0-9_./-]*")


class Unsupported(ValueError):
    def __init__(self, pointer, reason):
        super().__init__(reason)
        self.pointer = pointer


def require(condition, pointer, reason):
    if not condition:
        raise Unsupported(pointer, reason)


def exact(value, keys, path=""):
    require(type(value) is dict and value.keys() == set(keys), path, "unexpected or missing property")


def source(url):
    require(type(url) is str and len(url) <= 2048 and URL.fullmatch(url), "/url", "expected a plain HTTPS URL")
    return url


def mapping(rule, local):
    exact(rule, ["recipeVersion", "selector", "expectRows", "fields"] if local else ["url", "selector", "fields"])
    if local:
        require(type(rule["recipeVersion"]) is int and rule["recipeVersion"] == 1, "/recipeVersion", "version")
        require(rule["expectRows"] == "many", "/expectRows", "fixed row count has no Studio equivalent")
    css = rule["selector"]
    require(type(css) is str and len(css) <= 150 and ROW.fullmatch(css), "/selector", "use a guarded row tag")
    guards = re.findall(r"\[(" + DATA + r")\]", css)
    require(len(guards) == len(set(guards)) <= 10, "/selector", "duplicate or excessive guards")
    fields = rule["fields"]
    require(type(fields) is list and 1 <= len(fields) <= 10, "/fields", "expected one to ten fields")
    output = []
    seen = set()
    for i, field in enumerate(fields):
        path = f"/fields/{i}"
        keys = ["key", "css", "attr"]
        if local:
            keys.append("expect")
            if isinstance(field, dict) and "type" in field:
                keys.append("type")
        exact(field, keys, path)
        key = field["key"]
        require(type(key) is str and re.fullmatch(r"[a-zA-Z][a-zA-Z0-9_-]{0,40}", key), path + "/key", "field name")
        require(key not in seen, path + "/key", "duplicate field")
        seen.add(key)
        require(field["css"] == "", path + "/css", "a first match cannot preserve cardinality")
        require(type(field["attr"]) is str and len(field["attr"]) <= 128, path + "/attr", "attribute length")
        require(field["attr"] in guards, path + "/attr", "expected an attribute guaranteed by the row selector")
        mapped = {"key": key, "css": "", "attr": field["attr"]}
        if local:
            require(field["expect"] == "one", path + "/expect", "only the row itself has exactly one match")
            require(field.get("type", "string") == "string", path + "/type", "conversion would change values")
        else:
            mapped["expect"] = "one"
        output.append(mapped)
    return {"selector": css, "fields": output}


def to_local(request):
    rule = mapping(request, local=False)
    return {"profile": PROFILE, "url": source(request["url"]),
            "recipe": {"recipeVersion": 1, "expectRows": "many", **rule}}


def to_studio(binding):
    exact(binding, ["profile", "url", "recipe"])
    require(binding["profile"] == PROFILE, "/profile", "profile version")
    return {"url": source(binding["url"]), **mapping(binding["recipe"], local=True)}


def verify(binding, local, studio):
    """Compare two complete results for the same approved capture. No evidence is synthesized."""
    fields = to_studio(binding)["fields"]
    require(SCHEMA["result"].is_valid(local), "", "invalid v1 source record")
    require(local.get("status") == "ok" and local.get("coverage") == "complete"
            and local.get("diagnostics") == [], "", "incomplete CLI extraction")
    require(type(studio) is dict and studio.keys() <= {"rows", "elapsed", "truncated"}, "", "Studio result")
    require(type(studio.get("elapsed")) is int and studio["elapsed"] >= 0, "/elapsed", "elapsed milliseconds")
    require(studio.get("truncated", False) is False, "/truncated", "truncated Studio result")
    rows = studio.get("rows")
    require(type(rows) is list and len(rows) <= 100, "/rows", "row limit")
    keys = [field["key"] for field in fields]
    for i, row in enumerate(rows):
        exact(row, keys, f"/rows/{i}")
        for key in keys:
            value = row[key]
            require(type(value) is str and len(value.encode("utf-16-le")) <= 3000,
                    f"/rows/{i}/{key}", "expected at most 1500 UTF-16 units")
    require(len(json.dumps(rows, separators=(",", ":"))) <= 150000, "/rows", "result limit")
    require(local.get("rows") == rows, "/rows", "row values, order or count changed")
    return {"profile": PROFILE, "verifiedRows": len(rows)}


if __name__ == "__main__":
    try:
        require(sys.argv[1:] in (["import"], ["export"]), "", "choose import or export")
        data = sys.stdin.buffer.read(131073)
        require(len(data) <= 131072, "", "definition limit")
        payload = decode(data.decode("utf-8"))
        print(json.dumps(to_local(payload) if sys.argv[1] == "import" else to_studio(payload)))
    except Unsupported as error:
        print(json.dumps({"pointer": error.pointer, "reason": str(error)}), file=sys.stderr)
        sys.exit(2)
    except (ValueError, RecursionError):
        print(json.dumps({"pointer": "", "reason": "invalid JSON"}), file=sys.stderr)
        sys.exit(2)
