import it.skrape.publishing.stageAgentChannel

plugins { id("skrapeit.publishing.base") }

stageAgentChannel("stageCliMcp", "mcp")
pluginManager.withPlugin("skrapeit.publishing.npm") {
    stageAgentChannel("stageCliAgents", "agents")
}
