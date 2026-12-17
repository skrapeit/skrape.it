package it.skrape.internal.parser.nodes

internal fun Attributes.hasKey(key: String) = value(key) != null
internal fun Attributes.hasKeyIgnoreCase(key: String) = value(key, ignoreCase = true) != null
internal fun Attributes.put(attribute: Attribute) = put(attribute.key, attribute.value)
internal fun Attributes.isEmpty() = size == 0
internal fun Attributes.addAll(incoming: Attributes) = incoming.forEach { put(it) }
internal fun Attributes.convertXmlCharacters() = transform({ it }, XmlInfoset::text)
internal fun Attributes.adjustNames(adjust: (String) -> String) = transform(adjust)

internal operator fun Attributes.get(key: String) = value(key).orEmpty()

internal fun Attributes.clone() = Attributes(this)
