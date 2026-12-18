package it.skrape.browser.dom

import it.skrape.browser.BrowserStep

private fun String.jsLiteral(): String = buildString {
    append("'")
    for (char in this@jsLiteral) append("\\u").append(char.code.toUShort().toHexString())
    append("'")
}

private fun BrowserStep.Element.findElement(): String =
    "const el=actionTarget(${selector.jsLiteral()});if(!el)throw Error('missing target');"

internal fun BrowserStep.script(): String {
    val action = when (this) {
        is BrowserStep.JavaScript -> source
        is BrowserStep.WaitFor -> "drainTasks(250);${findElement()}"
        is BrowserStep.Click -> findElement() + "el.focus();el.click()"
        is BrowserStep.Fill -> findElement() + """
            if(!el.matches('input,textarea') || el.disabled || el.readOnly ||
                /^(checkbox|radio|hidden|file|button|submit)$/i.test(el.getAttribute('type')))throw Error('non-text target')
            el.focus()
            fillControl(el,${value.jsLiteral()})
        """
        is BrowserStep.Press -> """
            const el=document.activeElement||document.body
            const key=type=>el.dispatchEvent(new KeyboardEvent(type,{
                bubbles:true,cancelable:true,composed:true,key:'Enter',code:'Enter',keyCode:13
            }))
            const form=el.closest('form')
            if(key('keydown')&&key('keypress')&&form&&form.dispatchEvent(new Event('submit',{bubbles:true,cancelable:true}))){
                if((form.getAttribute('method')||'get').toLowerCase()!=='get')throw Error('unsupported form method')
                const target=new URL(form.getAttribute('action')||location.href,location.href)
                const encode=s=>encodeURIComponent(s).replace(/%20/g,'+')
                target.search=form.querySelectorAll('input[name]').filter(x=>!x.disabled)
                    .map(x=>encode(x.getAttribute('name'))+'='+encode(x.value)).join('&')
                bridge('navigate',0,target.href,'')
            }
            key('keyup')
        """
    }
    return "(function(){\n$action\n}).call(window)"
}
