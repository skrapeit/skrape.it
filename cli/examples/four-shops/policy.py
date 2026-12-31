"""Shared decisions for the synthetic four-shop example. Never rank a partial refresh."""

import re


# Independently reviewed shop identifiers for the black 256 GB Nova X1.
TARGETS = {"A": "NX1-256-BK", "B": "BLACK-256-X1", "C": "C256", "D": "D-42"}
REQUIRED = {
    "region": "DE", "currency": "EUR", "quantity": "1", "unit": "device",
    "condition": "new", "stock": "available", "terms": "public-full",
}


def cents(value):
    """Parse bounded, unsigned EUR amounts with no rounding or float conversion."""
    if not isinstance(value, str) or not re.fullmatch(r"[0-9]{1,9}(?:\.[0-9]{1,2})?", value):
        return None
    euros, _, fraction = value.partition(".")
    return int(euros) * 100 + int(fraction.ljust(2, "0"))


def money(amount):
    return f"{amount // 100}.{amount % 100:02d}"


def decide(record):
    source = record["source"]
    result = {
        "source": source, "decision": "unresolved", "rows": record["rows"],
        "evidence": [item["id"] for item in record["evidence"]],
        "diagnostics": record["diagnostics"],
    }
    if (record["status"] != "ok" or record["coverage"] != "complete"
            or record["diagnostics"] or len(record["rows"]) != 1):
        return dict(result, reason="extraction")
    row = record["rows"][0]
    expected = {"variant": TARGETS[source], **REQUIRED}
    prices = row.get("prices")
    if not isinstance(prices, list) or len(prices) != 1:
        return dict(result, reason="price-count")
    references = {f"{source}/1/{key}/1" for key in [*expected, "prices", "delivery"]}
    if record["evidenceTruncated"] or not references.issubset(result["evidence"]):
        return dict(result, reason="evidence")
    for field, required in expected.items():
        if not row.get(field):
            return dict(result, reason=field)
        if row[field] != required:
            return dict(result, decision="excluded", reason=field)
    price, delivery = cents(prices[0]), cents(row.get("delivery"))
    if price is None or delivery is None:
        return dict(result, reason="price" if price is None else "delivery")
    return dict(result, decision="confirmed", reason="matched", deliveredEUR=money(price + delivery), deliveredCents=price + delivery)


def overall(batch):
    """Apply the same price and evidence rules to a fresh compact result from the reviewed job."""
    summary = batch["summary"]
    if (summary["job"] != "nova-x1" or summary["jobVersion"] != 1
            or summary["freshness"] != "within_window" or summary["incomplete"] or summary["exit"] != 0):
        return None
    if [item["source"] for item in batch["results"]] != list(TARGETS):
        return None
    eligible = []
    for item in batch["results"]:
        if item["issuesTruncated"] or item["rowsOmitted"]:
            return None
        offer = decide({**item, "evidence": [{"id": ref} for ref in item["evidence"]], "diagnostics": item["issues"]})
        if offer["decision"] == "unresolved":
            return None
        if offer["decision"] == "confirmed":
            eligible.append(offer)
    return cheapest(eligible)


def cheapest(eligible):
    minimum = min((item["deliveredCents"] for item in eligible), default=None)
    return [item["source"] for item in eligible if item["deliveredCents"] == minimum]
