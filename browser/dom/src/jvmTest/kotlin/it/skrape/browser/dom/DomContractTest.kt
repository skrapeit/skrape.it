package it.skrape.browser.dom

import it.skrape.test.*
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS

private fun factory(engine: ScriptEngine) = LocalBrowserFactory { configure ->
    val backend = domBrowser(engine, configureNavigation = configure)
    LocalBrowser(backend) { html -> backend.renderHtml(html) }
}

@Tag("dom-runtime")
class QuickJsLocalNavigationTest : LocalNavigationContract(factory(ScriptEngine.QUICK_JS))

@Tag("dom-runtime")
@EnabledOnOs(OS.MAC)
class JavaScriptCoreLocalNavigationTest : LocalNavigationContract(factory(ScriptEngine.JAVA_SCRIPT_CORE))

@Tag("dom-runtime")
class QuickJsBrowserActionsTest : BrowserActionsContract(factory(ScriptEngine.QUICK_JS))

@Tag("dom-runtime")
@EnabledOnOs(OS.MAC)
class JavaScriptCoreBrowserActionsTest : BrowserActionsContract(factory(ScriptEngine.JAVA_SCRIPT_CORE))

@Tag("dom-runtime")
class QuickJsLocalProxyTest : LocalProxyContract(factory(ScriptEngine.QUICK_JS))

@Tag("dom-runtime")
@EnabledOnOs(OS.MAC)
class JavaScriptCoreLocalProxyTest : LocalProxyContract(factory(ScriptEngine.JAVA_SCRIPT_CORE))
