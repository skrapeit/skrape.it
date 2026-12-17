import org.testcontainers.containers.GenericContainer
import org.testcontainers.utility.DockerImageName

public object Testcontainer {
    public val httpBin: String by lazy {
        val container = HttpBinContainer().apply { start() }
        "http://${container.host}:${container.getMappedPort(container.internalPort)}"
    }
}

private class HttpBinContainer(
    version: String = "latest",
    val internalPort: Int = 80,
) : GenericContainer<HttpBinContainer>(DockerImageName.parse("kennethreitz/httpbin:$version")) {
    init {
        withExposedPorts(internalPort)
    }
}
