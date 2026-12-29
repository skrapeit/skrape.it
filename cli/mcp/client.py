"""Optional interoperability smoke test with mcp==1.30.0 and the checked-in fixtures."""

import asyncio
import json
from pathlib import Path
import sys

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


if __name__ == "__main__":
    asyncio.run(main())
