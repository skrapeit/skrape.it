"""Optional interoperability test using the official Python mcp 1.30.0 SDK."""
import asyncio
from pathlib import Path
import sys

from mcp import ClientSession, StdioServerParameters
from mcp.client.stdio import stdio_client


async def main():
    directory = Path(__file__).resolve().parent
    server = StdioServerParameters(
        command=str(Path(sys.argv[1]).resolve()),
        args=["session", str(directory / "shop-b.html"), "--mcp",
              "--recipe", str(directory / "shop-b-recipe.json"),
              "--plan", str(directory / "shop-b.json"), "--param", "region=DE"],
    )
    async with stdio_client(server) as (reader, writer):
        async with ClientSession(reader, writer) as session:
            await session.initialize()
            assert [tool.name for tool in (await session.list_tools()).tools] == ["browser_session"]
            handle = {}

            async def call(op, **args):
                result = await session.call_tool("browser_session", {"op": op, **handle, **args})
                assert not result.isError, result
                observation = result.structuredContent["observation"]
                handle.update(session=observation["session"], ifRevision=observation["revision"])
                return observation

            await call("open")
            assert (await call("inspect"))["actions"][0]["matched"] == 1
            for index in range(1, 6):
                await call("act", step=index)
            assert (await call("extract"))["rows"] == [{"sku": "BLACK-256-X1", "region": "DE", "cents": 48900}]
            assert len((await call("export"))["bundle"]["plan"]["steps"]) == 5
            assert (await call("close"))["closed"]
            print("Live MCP discovery, five steps, extraction, export and close passed")


if __name__ == "__main__":
    asyncio.run(main())
