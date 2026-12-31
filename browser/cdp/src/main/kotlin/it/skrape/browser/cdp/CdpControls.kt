package it.skrape.browser.cdp

import it.skrape.browser.BrowserControl
import it.skrape.browser.BrowserFailure
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal class CdpControls(
    private val awaitElement: (String, String) -> JsonElement,
    private val command: (String, JsonObject) -> Unit,
) {
    fun click(selector: String, beforePress: () -> Unit = {}) {
        val point = awaitElement(selector, POINTER_TARGET).jsonObject
        beforePress()
        dispatchMouse("mousePressed", point)
        dispatchMouse("mouseReleased", point)
    }

    fun perform(label: String, control: BrowserControl) {
        val action = when (control) {
            is BrowserControl.Select -> control.selectionScript()
            is BrowserControl.Check -> checkboxScript(true)
            is BrowserControl.Uncheck -> checkboxScript(false)
            is BrowserControl.ScrollTo -> SCROLL_TO
            is BrowserControl.Hover -> POINTER_TARGET
        }
        val result = try {
            awaitElement(control.selector, action)
        } catch (_: BrowserFailure) {
            throw BrowserFailure("CDP could not perform $label")
        }
        if (control is BrowserControl.Hover) {
            dispatchMouse("mouseMoved", result.jsonObject)
        } else {
            requireControlSuccess(label, result.jsonPrimitive.content)
        }
    }

    private fun dispatchMouse(type: String, point: JsonObject) {
        command("Input.dispatchMouseEvent", buildJsonObject {
            put("type", type)
            put("x", point.getValue("x").jsonPrimitive.double)
            put("y", point.getValue("y").jsonPrimitive.double)
            if (type != "mouseMoved") {
                put("button", "left")
                put("clickCount", 1)
            }
        })
    }
}

// Each control reads and changes state in one evaluation. Only a missing element returns null
// to the shared selector loop. Never run a control again after dispatching an event.
private fun BrowserControl.Select.selectionScript(): String = """
    if (!(element instanceof HTMLSelectElement) || element.multiple) return "expected a single select";
    if (element.matches(':disabled')) return "disabled";
    const value = ${JsonPrimitive(value)};
    const options = Array.from(element.options).filter(option => option.value === value);
    if (!options.length) return "missing option";
    if (options.length > 1) return "duplicate option";
    const option = options[0];
    if (option.matches(':disabled')) return "disabled";
    if (option.selected) return "ok";
    element.selectedIndex = option.index;
    element.dispatchEvent(new Event('input', { bubbles: true, composed: true }));
    element.dispatchEvent(new Event('change', { bubbles: true }));
    return element.isConnected && !element.multiple && element.selectedOptions[0] === option &&
        element.value === value ? "ok" : "state rejected";
""".trimIndent()

private fun checkboxScript(checked: Boolean): String = """
    if (!(element instanceof HTMLInputElement) || element.type !== 'checkbox') return "expected a checkbox";
    if (element.matches(':disabled')) return "disabled";
    const checked = $checked;
    if (element.checked !== checked) element.click();
    return element.isConnected && element.type === 'checkbox' &&
        element.checked === checked ? "ok" : "state rejected";
""".trimIndent()

private const val SCROLL_TO = """
    if (!element.getClientRects().length) return "no layout box";
    element.scrollIntoView({ behavior: 'instant', block: 'center', inline: 'center' });
    return "ok";
"""

// Never include strings supplied by a page in the diagnostic.
private fun requireControlSuccess(label: String, result: String) {
    when (result) {
        "ok" -> Unit
        "disabled", "missing option", "duplicate option", "expected a checkbox", "expected a single select",
        "state rejected", "no layout box" -> throw BrowserFailure("CDP rejected $label: $result")
        else -> throw BrowserFailure("CDP could not perform $label")
    }
}

// Wait for two matching frames before moving or pressing the pointer.
private const val POINTER_TARGET = """
    return (async () => {
        // A transform can report the same bounds twice while it is starting or delayed.
        function hasFiniteMotion() {
            if (typeof element.getAnimations !== 'function') return false;
            return element.getAnimations().some(animation => {
                const effect = animation.effect;
                if (animation.playState !== 'running' || animation.playbackRate === 0 ||
                        !Number.isFinite(effect?.getComputedTiming?.().endTime)) return false;
                return effect.getKeyframes?.().some(frame =>
                    'transform' in frame || 'translate' in frame || 'rotate' in frame || 'scale' in frame);
            });
        }
        element.scrollIntoView({ block: 'center', inline: 'center' });
        await new Promise(requestAnimationFrame);
        if (hasFiniteMotion()) return null;
        const before = element.getBoundingClientRect();
        await new Promise(requestAnimationFrame);
        const rect = element.getBoundingClientRect();
        if (before.x !== rect.x || before.y !== rect.y ||
                before.width !== rect.width || before.height !== rect.height || hasFiniteMotion()) return null;
        if (firstMatch() !== element) return null;
        const x = rect.x + rect.width / 2;
        const y = rect.y + rect.height / 2;
        const root = element.getRootNode();
        if (!element.contains(root.elementFromPoint(x, y))) {
            throw new Error('Element center is outside its clickable area');
        }
        return { x, y };
    })();
"""
