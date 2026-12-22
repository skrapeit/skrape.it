package it.skrape.verification

import org.w3c.dom.Element
import java.io.File
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory

private const val DOCUMENTATION = "https://github.com/skrapeit/skrape.it/tree/master/docs/2.0"

internal data class Coordinates(val group: String, val module: String, val version: String)
internal data class Dependency(val coordinates: Coordinates, val scope: String = "compile")

internal fun File.xmlRoot(): Element = inputStream().use { it.xmlRoot() }

internal fun InputStream.xmlRoot(): Element {
    val factory = DocumentBuilderFactory.newNSInstance()
    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    return factory.newDocumentBuilder().parse(this).documentElement
}

private fun Element.children(tag: String): List<Element> = (0 until childNodes.length)
    .mapNotNull { childNodes.item(it) as? Element }.filter { it.tagName == tag }

private fun Element.text(tag: String) = children(tag).singleOrNull()?.textContent.orEmpty()

private fun Element.coordinates() = Coordinates(text("groupId"), text("artifactId"), text("version"))

internal fun File.readPom(expected: Coordinates): List<Dependency> {
    val project = xmlRoot()
    check(project.coordinates() == expected) { "Wrong coordinates in $name" }
    check(project.text("url") == DOCUMENTATION) { "Missing versioned docs in $name" }
    val dependencies = project.getElementsByTagName("dependency")
    return (0 until dependencies.length).map {
        val dependency = dependencies.item(it) as Element
        Dependency(dependency.coordinates(), dependency.text("scope").ifEmpty { "compile" })
    }
}
