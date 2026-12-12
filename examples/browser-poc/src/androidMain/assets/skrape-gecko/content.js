const port = browser.runtime.connectNative("skrape_browser");

async function waitFor(selector, deadline) {
    while (performance.now() < deadline) {
        const element = document.querySelector(selector);
        if (element) return element;
        await new Promise(resolve => setTimeout(resolve, 40));
    }
    throw new Error("Missing selector: " + selector);
}

port.onMessage.addListener(async request => {
    const deadline = performance.now() + request.timeout;
    try {
        for (const step of request.steps) {
            if (step.type === "javascript") {
                // Firefox evaluates window.eval in the page world, where page globals are visible.
                if (window.eval(step.expression) !== "ok") {
                    throw new Error("JavaScript action did not complete");
                }
                continue;
            }
            const element = await waitFor(step.selector, deadline);
            if (step.type === "fill") {
                element.value = step.value;
                element.dispatchEvent(new Event("input", { bubbles: true }));
                element.dispatchEvent(new Event("change", { bubbles: true }));
            } else if (step.type === "click") {
                element.click();
            }
        }
        port.postMessage({
            html: document.documentElement.outerHTML,
            url: location.href,
        });
    } catch (error) {
        port.postMessage({ error: error?.message ?? String(error) });
    }
});
