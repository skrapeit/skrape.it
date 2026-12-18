package it.skrape.browser.scripted

import it.skrape.test.*
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS

private fun factory(engine: ScriptEngine) = LocalBrowserFactory { configure ->
    val backend = scriptedBrowser(engine, configureNavigation = configure)
    LocalBrowser(backend) { html -> runBlocking { backend.renderHtml(html) } }
}

@Tag("scripted-runtime")
class QuickJsLocalNavigationTest : LocalNavigationContract(factory(ScriptEngine.QUICK_JS))

@Tag("scripted-runtime")
@EnabledOnOs(OS.MAC)
class JavaScriptCoreLocalNavigationTest : LocalNavigationContract(factory(ScriptEngine.JAVA_SCRIPT_CORE))

@Tag("scripted-runtime")
class QuickJsBrowserActionsTest : BrowserActionsContract(factory(ScriptEngine.QUICK_JS))

@Tag("scripted-runtime")
@EnabledOnOs(OS.MAC)
class JavaScriptCoreBrowserActionsTest : BrowserActionsContract(factory(ScriptEngine.JAVA_SCRIPT_CORE))

@Tag("scripted-runtime")
class QuickJsLocalProxyTest : LocalProxyContract(factory(ScriptEngine.QUICK_JS))

@Tag("scripted-runtime")
@EnabledOnOs(OS.MAC)
class JavaScriptCoreLocalProxyTest : LocalProxyContract(factory(ScriptEngine.JAVA_SCRIPT_CORE))
