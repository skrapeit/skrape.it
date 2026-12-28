"""Optional interoperability smoke test with mcp==1.30.0 and the checked-in fixtures."""

import asyncio
import json
from pathlib import Path
import sys
import shutil
from tempfile import TemporaryDirectory

from mcp import ClientSession, StdioServerParameters
from mcp.client.stdio import stdio_client


async def main():
    examples = Path(__file__).resolve().parents[1] / "contracts/v1/examples"
    server = StdioServerParameters(
        command=str(Path(sys.argv[1]).resolve()),
        args=["mcp", "--document", f"shop={examples / 'a.html'}"],
    )
    async with stdio_client(server) as (reader, writer):
        async with ClientSession(reader, writer) as session:
            hello = await session.initialize()
            assert hello.protocolVersion == "2025-11-25"
            tools = await session.list_tools()
            assert {item.name for item in tools.tools} == {"inspect_page", "extract_rows", "explain_result"}
            inspection = await session.call_tool("inspect_page", {"document": "shop"})
            assert inspection.structuredContent["inspection"]["untrusted"]
            recipe = json.loads((examples / "offer.json").read_text())
            result = await session.call_tool("extract_rows", {"document": "shop", "recipe": recipe})
            report = result.structuredContent["report"]
            assert report["results"][0]["rows"] == [{"price": 49900, "variant": "NX1-256-BK"}]
            lookup = await session.call_tool("explain_result", {"run": report["summary"]["run"]})
            assert lookup.structuredContent["explanation"]["evidence"] == report["results"][0]["evidence"]
            denied = await session.call_tool("inspect_page", {"document": "another"})
            assert denied.isError and denied.structuredContent["error"]["code"] == "DENIED"
            print("Discovery, inspection, extraction, evidence and denial passed")
    with TemporaryDirectory() as directory:
        fixtures = Path(directory).resolve() / "shop"
        shutil.copytree(Path(__file__).resolve().parents[1] / "examples/four-shops/fixtures", fixtures)
        await exercise_job(fixtures)


async def exercise_job(fixtures):
    server = StdioServerParameters(
        command=str(Path(sys.argv[1]).resolve()), args=["mcp", "--job", str(fixtures / "job.json")],
    )
    async with stdio_client(server) as (reader, writer):
        async with ClientSession(reader, writer) as session:
            await session.initialize()
            assert {item.name for item in (await session.list_tools()).tools} == {"run_job", "explain_result"}
            request = {"job": "nova-x1", "jobVersion": 1,
                       "require": {"source": "B", "field": "region", "value": "DE"}}
            previous = None
            for operation, attempts in (("initial", 4), ("unchanged", 4), ("retry", 1)):
                args = request if attempts == 4 else request | {"previous": previous, "retry": "D"}
                response = await session.call_tool("run_job", args)
                assert not response.isError and response.structuredContent["untrusted"]
                refresh = response.structuredContent["refresh"]
                rows, summary = refresh["results"], refresh["summary"]
                assert summary["readAttempts"] == attempts and summary["requests"] == 0
                assert [source["source"] for source in rows] == ["A", "B", "C", "D"]
                assert rows[1]["rows"][0]["region"] == "DE"
                assert rows[3]["rows"][0]["prices"] == ["469.00", "519.00"]
                # Count the single tools/call request with a fixed-width id, independently of SDK framing.
                frame = {"jsonrpc": "2.0", "id": 1, "method": "tools/call",
                         "params": {"name": "run_job", "arguments": args}}
                size = len(json.dumps(frame, separators=(",", ":")).encode()) + 1
                print(operation, "1 tool call,", size, "canonical request bytes,", summary["decodedBytes"], "input bytes")
                previous = summary["run"]
            assert summary["freshness"] == "unknown"
            print("Declined overall ranking. Capture freshness unknown and D has two prices.")
            (fixtures / "d.html").unlink()
            missing = await session.call_tool("run_job", request)
            failed = missing.structuredContent["refresh"]
            assert failed["results"][3]["status"] == "failed"
            shutil.copyfile(fixtures / "d-corrected.html", fixtures / "d.html")
            args = request | {"previous": failed["summary"]["run"], "retry": "D"}
            repaired = (await session.call_tool("run_job", args)).structuredContent["refresh"]
            assert repaired["summary"]["readAttempts"] == 1
            assert repaired["results"][3]["rows"][0]["prices"] == ["469.00"]
            assert [r["readAt"] for r in repaired["results"][:3]] == [r["readAt"] for r in failed["results"][:3]]
            frame["params"]["arguments"] = args
            size = len(json.dumps(frame, separators=(",", ":")).encode()) + 1
            print("failed-source retry 1 tool call,", size, "canonical request bytes,",
                  repaired["summary"]["decodedBytes"], "input bytes")


if __name__ == "__main__":
    asyncio.run(main())
