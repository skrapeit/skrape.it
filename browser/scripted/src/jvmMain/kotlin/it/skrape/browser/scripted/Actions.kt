package it.skrape.browser.scripted

import it.skrape.browser.BrowserStep

private fun literal(text: String): String = text.toCharArray().joinToString("", "'", "'") {
    "\\u" + it.code.toUShort().toHexString()
}

internal fun BrowserStep.script(): String {
    val find = if (this is BrowserStep.Element) {
        "const el=document.querySelector(" + literal(selector) + ");if(!el)throw Error('missing target');"
    } else {
        ""
    }
    val action = when (this) {
        is BrowserStep.JavaScript -> source
        is BrowserStep.WaitFor -> "drainTasks(250);" + find
        is BrowserStep.Fill -> find + """
            if(!el.matches('input,textarea') || el.disabled || el.readOnly ||
                /^(checkbox|radio|hidden|file|button|submit)$/i.test(el.getAttribute('type')))throw Error('non-text target')
            el.focus()
            el.value=${literal(value)}
            for (const type of ['input','change'])el.dispatchEvent(new Event(type,{bubbles:true}))
        """
        is BrowserStep.Click -> find + "el.focus();el.click()"
        is BrowserStep.Press -> """
            const el=document.activeElement||document.body
            const ev=Object.assign(new Event('keydown',{bubbles:true,cancelable:true}),{key:'Enter',code:'Enter'})
            const form=el.closest('form')
            if(el.dispatchEvent(ev)&&form&&form.dispatchEvent(new Event('submit',{bubbles:true,cancelable:true}))){
                if((form.getAttribute('method')||'get').toLowerCase()!=='get')throw Error('unsupported form method')
                const target=new URL(form.getAttribute('action')||location.href,location.href)
                const encode=s=>encodeURIComponent(s).replace(/%20/g,'+')
                target.search=form.querySelectorAll('input[name]').filter(x=>!x.disabled)
                    .map(x=>encode(x.getAttribute('name'))+'='+encode(x.value)).join('&')
                bridge('navigate',0,target.href,'')
            }
        """
    }
    return "(function(){\n$action\n}).call(window)"
}
