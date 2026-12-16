@file:MustUseReturnValues

package it.skrape.fetcher

import it.skrape.SkrapeItDsl
import kotlin.io.encoding.Base64

@SkrapeItDsl
public interface Authentication {
    public fun toHeaderValue(): String
}

@SkrapeItDsl
public class BasicAuth(
    public var username: String = "",
    public var password: String = ""
): Authentication {
    override fun toHeaderValue(): String = "Basic ${Base64.encode("$username:$password".encodeToByteArray())}"
}

@SkrapeItDsl
public class BearerAuth(
    public val token: String,
): Authentication {
    override fun toHeaderValue(): String = "Bearer $token"
}

public fun basic(init: BasicAuth.() -> Unit): Authentication = BasicAuth().also(init)
public fun bearer(token: String): Authentication = BearerAuth(token)
