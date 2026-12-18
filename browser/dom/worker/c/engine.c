#include "worker.h"
#include <quickjs.h>
#include "bootstrap.h"
#include "wasm.h"
#ifdef __APPLE__
#include <JavaScriptCore/JavaScript.h>
#endif
#include <stdio.h>
#include <stdlib.h>
#include <time.h>

static uint64_t monotonic_ns(void) {
    struct timespec now;
    clock_gettime(CLOCK_MONOTONIC, &now);
    return (uint64_t)now.tv_sec * 1000000000 + now.tv_nsec;
}

struct ScriptEngine {
#ifdef __APPLE__
    JSGlobalContextRef apple;
#endif
    JSRuntime *runtime;
    JSContext *ctx;
    void *owner;
    Dispatch dispatch;
    uint64_t deadline;
    JSValue pending, reason;
    char error[1024];
};

struct ScriptCall {
    JSContext *ctx;
    const uint16_t *args[3];
    size_t lengths[3];
    JSValue answer;
#ifdef __APPLE__
    JSContextRef apple;
    JSValueRef appleAnswer;
#endif
};

const uint16_t *skrape_arg(ScriptCall *call, int i) { return call->args[i]; }
int skrape_length(ScriptCall *call, int i) { return (int)call->lengths[i]; }

void skrape_answer(ScriptCall *call, const uint16_t *chars, int n) {
#ifdef __APPLE__
    if (call->apple) {
        JSStringRef value = JSStringCreateWithCharacters(chars, n);
        call->appleAnswer = JSValueMakeString(call->apple, value);
        JSStringRelease(value);
    } else
#endif
    {
        call->answer = JS_NewStringUTF16(call->ctx, chars, n);
    }
}

// All conversions and JSValues are owned by this synchronous call.
static JSValue bridge(JSContext *ctx, JSValueConst receiver, int argc, JSValueConst *argv) {
    ScriptEngine *engine = JS_GetContextOpaque(ctx);
    int32_t node;
    if (argc != 4 || JS_ToInt32(ctx, &node, argv[1]))
        return JS_ThrowTypeError(ctx, "invalid bridge call");
    ScriptCall call = {.ctx = ctx, .answer = JS_UNDEFINED};
    for (int i = 0; i < 3; i++) {
        call.args[i] = JS_ToCStringLenUTF16(ctx, &call.lengths[i], argv[i ? i+1 : 0]);
        if (!call.args[i]) {
            call.answer = JS_EXCEPTION;
            break;
        }
    }
    if (JS_IsUndefined(call.answer))
        engine->dispatch(engine->owner, &call, node);
    for (int i = 0; i < 3; i++)
        if (call.args[i]) JS_FreeCStringUTF16(ctx, call.args[i]);
    if (JS_IsUndefined(call.answer)) return JS_ThrowTypeError(ctx, "DOM bridge rejected operation");
    return call.answer;
}

#include "modules.h"

static void clear_pending(ScriptEngine *e) {
    JS_FreeValue(e->ctx, e->pending);
    JS_FreeValue(e->ctx, e->reason);
    e->pending = e->reason = JS_UNDEFINED;
}

static void rejection(JSContext *ctx, JSValueConst promise, JSValueConst reason, bool handled, void *owner) {
    ScriptEngine *e = owner;
    if (handled) {
        if (JS_IsStrictEqual(ctx, promise, e->pending)) clear_pending(e);
        return;
    }
    clear_pending(e);
    e->pending = JS_DupValue(ctx, promise);
    e->reason = JS_DupValue(ctx, reason);
}

static int interrupted(JSContext *ctx, void *owner) {
    return monotonic_ns() > ((ScriptEngine *)owner)->deadline;
}

void skrape_close(ScriptEngine *e) {
#ifdef __APPLE__
    if (e->apple) JSGlobalContextRelease(e->apple);
#endif
    if (e->ctx) {
        clear_pending(e);
        JS_FreeContext(e->ctx);
    }
    if (e->runtime) JS_FreeRuntime(e->runtime);
    free(e);
}

// Only the embedded, build-time bytecode can reach this reader. JavaScriptCore
// already provides WebAssembly. QuickJS loads its implementation on first use.
static JSValue load_wasm(JSContext *ctx, JSValueConst receiver, int argc, JSValueConst *argv) {
    JSValue code = JS_ReadObject(ctx, wasm_js, wasm_js_size, JS_READ_OBJ_BYTECODE);
    return JS_IsException(code) ? JS_EXCEPTION : JS_EvalFunction(ctx, code);
}

static const JSCFunctionListEntry globals[] = {
    JS_CFUNC_DEF("bridge", 4, bridge),
    JS_CFUNC_DEF("loadWasm", 0, load_wasm),
};

ScriptEngine *skrape_open(void *owner, Dispatch dispatch) {
    ScriptEngine *e = calloc(1, sizeof(*e));
    if (!e) return NULL;
    e->dispatch = dispatch;
    e->owner = owner;
    e->runtime = JS_NewRuntime();
    if (!e->runtime) goto fail;
    JS_SetMemoryLimit(e->runtime, 64ul<<20);
    JS_SetMaxStackSize(e->runtime, 512<<10);
    e->ctx = JS_NewContext(e->runtime);
    if (!e->ctx) goto fail;
    e->reason = e->pending = JS_UNDEFINED;
    JS_SetContextOpaque(e->ctx, e);
    JSValue obj = JS_GetGlobalObject(e->ctx);
    int status = JS_SetPropertyFunctionList(e->ctx, obj, globals, sizeof(globals) / sizeof(globals[0]));
    JS_FreeValue(e->ctx, obj);
    if (status < 0) goto fail;
    JS_SetModuleLoaderFunc(e->runtime,normalize,load_module,e);
    JS_SetHostPromiseRejectionTracker(e->runtime, rejection, e);
    JS_SetInterruptHandler(e->runtime, interrupted, e);
    return e;
fail:
    skrape_close(e);
    return NULL;
}

static const char *failure(ScriptEngine *e, JSValue value) {
    const char *message = JS_ToCString(e->ctx, value);
    snprintf(e->error, sizeof(e->error), "%s", message && *message ? message : "JavaScript error");
    if (message) JS_FreeCString(e->ctx, message);
    JS_FreeValue(e->ctx, value);
    return e->error;
}

#ifdef __APPLE__
static const char *apple_eval(ScriptEngine *, const char *, int);
#endif

const char *skrape_eval(ScriptEngine *e, const char *code, int n, const char *name, int module) {
#ifdef __APPLE__
    if (e->apple) return apple_eval(e, code, n);
#endif
    e->deadline = monotonic_ns() + 500000000;
    JSValue value;
    if (!code || module) {
        // Only the trusted build output can reach the bytecode reader. All page input is source.
        value = !code ? JS_ReadObject(e->ctx, host_js, host_js_size, JS_READ_OBJ_BYTECODE)
                      : compile_module(e->ctx, name, code, n);
        if (!JS_IsException(value)) value = JS_EvalFunction(e->ctx, value);
    } else {
        value = JS_Eval(e->ctx, code, n, name, JS_EVAL_TYPE_GLOBAL);
    }
    if (JS_IsException(value)) return failure(e, JS_GetException(e->ctx));
    JS_FreeValue(e->ctx, value);
    JSContext *job = NULL;
    for (int i=0; JS_IsJobPending(e->runtime); ++i) {
        if (i >= 10000 || interrupted(e->ctx, e)) return "job budget";
        if (JS_ExecutePendingJob(e->runtime, &job) < 0) return failure(e, JS_GetException(e->ctx));
    }
    if (!JS_IsUndefined(e->pending)) {
        JSValue reason = JS_DupValue(e->ctx, e->reason);
        clear_pending(e);
        return failure(e, reason);
    }
    return NULL;
}
#ifdef __APPLE__
#include <CoreFoundation/CoreFoundation.h>
#include <JavaScriptCore/JSStringRefCF.h>
#include <math.h>

static JSValueRef apple_bridge(JSContextRef ctx, JSObjectRef function, JSObjectRef receiver,
                               size_t count, const JSValueRef argv[], JSValueRef *error) {
    ScriptEngine *e = JSObjectGetPrivate(JSContextGetGlobalObject(ctx));
    ScriptCall call = {.apple = ctx};
    JSStringRef strings[3] = {NULL};
    if (count != 4 || !e) goto done;
    double node = JSValueToNumber(ctx, argv[1], error);
    if (*error || !isfinite(node) || node < 0 || node > INT32_MAX) goto done;
    for (int i=0; i<3; i++) {
        strings[i] = JSValueToStringCopy(ctx, argv[i ? i+1 : 0], error);
        if (!strings[i] || *error) goto done;
        call.args[i] = JSStringGetCharactersPtr(strings[i]);
        call.lengths[i] = JSStringGetLength(strings[i]);
    }
    e->dispatch(e->owner, &call, (int)node);
done:
    for (int i=0; i<3; i++) if (strings[i]) JSStringRelease(strings[i]);
    if (call.appleAnswer) return call.appleAnswer;
    if (!*error) {
        JSStringRef text = JSStringCreateWithUTF8CString("DOM bridge rejected operation");
        JSValueRef message = JSValueMakeString(ctx, text);
        *error = JSObjectMakeError(ctx, 1, &message, NULL);
        JSStringRelease(text);
    }
    return JSValueMakeUndefined(ctx);
}

ScriptEngine *skrape_open_apple(void *owner, Dispatch dispatch) {
    ScriptEngine *e = calloc(1, sizeof(*e));
    if (!e) return NULL;
    e->owner = owner;
    e->dispatch = dispatch;
    JSClassDefinition definition = kJSClassDefinitionEmpty;
    JSClassRef type = JSClassCreate(&definition);
    e->apple = JSGlobalContextCreate(type);
    JSClassRelease(type);
    if (!e->apple) goto fail;
    JSObjectRef global = JSContextGetGlobalObject(e->apple);
    if (!JSObjectSetPrivate(global, e)) goto fail;
    JSStringRef key = JSStringCreateWithUTF8CString("bridge");
    JSObjectRef fn = JSObjectMakeFunctionWithCallback(e->apple, key, apple_bridge);
    JSValueRef error = NULL;
    JSObjectSetProperty(e->apple, global, key, fn, kJSPropertyAttributeNone, &error);
    JSStringRelease(key);
    if (error) goto fail;
    return e;
fail:
    skrape_close(e);
    return NULL;
}

static const char *apple_eval(ScriptEngine *e, const char *code, int n) {
    // Use the byte count even when an inline script contains a zero byte.
    CFStringRef source = CFStringCreateWithBytes(NULL, (const UInt8 *)code, n, kCFStringEncodingUTF8, false);
    if (!source) return "invalid script encoding";
    JSStringRef text = JSStringCreateWithCFString(source);
    CFRelease(source);
    JSValueRef error = NULL;
    JSEvaluateScript(e->apple, text, NULL, NULL, 1, &error);
    JSStringRelease(text);
    if (!error) return NULL;
    JSStringRef message = JSValueToStringCopy(e->apple, error, NULL);
    if (!message) return "JavaScript error";
    size_t size = JSStringGetUTF8CString(message, e->error, sizeof(e->error));
    JSStringRelease(message);
    return size > 1 ? e->error : "JavaScript error";
}

#else
ScriptEngine *skrape_open_apple(void *owner, Dispatch dispatch) { return NULL; }
#endif
