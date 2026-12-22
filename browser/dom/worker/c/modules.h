// Both classic import() and module dependencies use the page-local resource port.
static JSValue module_call(JSContext *ctx, const char *op, const char *name, const char *base) {
    JSValue args[] = { JS_NewString(ctx,op), JS_NewInt32(ctx,0), JS_NewString(ctx,name), JS_NewString(ctx,base) };
    JSValue result = JS_EXCEPTION;
    if (!JS_IsException(args[0]) && !JS_IsException(args[2]) && !JS_IsException(args[3]))
        result=bridge(ctx,JS_UNDEFINED,4,args);
    for (int i=0;i<4;i++) JS_FreeValue(ctx,args[i]);
    return result;
}

static char *normalize(JSContext *ctx, const char *base, const char *name, void *owner) {
    JSValue value=module_call(ctx,"moduleURL",name,base ? base : "");
    if (JS_IsException(value)) return NULL;
    const char *url=JS_ToCString(ctx,value);
    char *result=url ? js_strdup(ctx,url) : NULL;
    if (url) JS_FreeCString(ctx,url);
    JS_FreeValue(ctx,value);
    return result;
}

static JSValue compile_module(JSContext *ctx, const char *name, const char *src, size_t size) {
    JSValue code=JS_Eval(ctx,src,size,name,JS_EVAL_TYPE_MODULE | JS_EVAL_FLAG_COMPILE_ONLY);
    if (JS_IsException(code)) return code;
    JSValue meta=JS_GetImportMeta(ctx,JS_VALUE_GET_PTR(code));
    if (JS_IsException(meta)) {
        JS_FreeValue(ctx,code);
        return JS_EXCEPTION;
    }
    JSValue url=module_call(ctx,"moduleCompiled",name,"");
    int ok=!JS_IsException(url) && JS_SetPropertyStr(ctx,meta,"url",url)>=0;
    JS_FreeValue(ctx,meta);
    if (ok) return code;
    JS_FreeValue(ctx,code);
    return JS_EXCEPTION;
}

static JSModuleDef *load_module(JSContext *ctx, const char *name, void *owner) {
    // Loading a dependency can block on the parent. Share one bounded allowance
    // across the entire realm. Compilation and execution still use the script clock.
    ScriptEngine *engine = owner;
    uint64_t start = monotonic_ns();
    JSValue value=module_call(ctx,"moduleSource",name,"");
    uint64_t elapsed = monotonic_ns() - start;
    uint64_t credit = elapsed < engine->module_credit ? elapsed : engine->module_credit;
    engine->module_credit -= credit;
    engine->deadline += credit;
    if (JS_IsException(value)) return NULL;
    size_t size;
    const char *src=JS_ToCStringLen(ctx,&size,value);
    JSValue code=src ? compile_module(ctx,name,src,size) : JS_EXCEPTION;
    if (src) JS_FreeCString(ctx,src);
    JS_FreeValue(ctx,value);
    if (JS_IsException(code)) return NULL;
    JSModuleDef *module=JS_VALUE_GET_PTR(code);
    JS_FreeValue(ctx,code); // The realm's module registry holds its own reference.
    return module;
}
