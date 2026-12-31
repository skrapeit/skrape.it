package it.skrape.browser.cdp

import it.skrape.browser.BrowserEvaluation

// Keep injected source outside the serializer's lexical scope. Top-level promises are
// awaited. The result expression is never used as a readiness check.
internal fun predicateScript(source: String): String = """
    (async read => {
        let ready;
        try { ready = await read(); } catch (_) { return {error:'SCRIPT'}; }
        return typeof ready === 'boolean' ? {ready} : {error:'INVALID_PREDICATE'};
    })(async () => (
        $source
    ))
"""

internal fun resultScript(source: String): String = """
    (async read => {
        let value;
        try { value = await read(); } catch (_) { return {error:'SCRIPT'}; }
        if (value === undefined) return {error:'UNDEFINED'};
        $SERIALIZER
        try {
            write(value, 0);
            return {json: parts.join(''), snapshot: $SNAPSHOT_SCRIPT};
        } catch (_) {
            return {error: failure};
        }
    })(async () => (
        $source
    ))
"""

// JSON.stringify on the whole object silently drops undefined, calls toJSON and builds
// an unbounded string. Only quote primitive tokens. Charge their UTF-8 bytes as we go.
private const val SERIALIZER = """
    let remaining = ${BrowserEvaluation.MAX_BYTES};
    let failure = 'NOT_JSON';
    const encoder = new TextEncoder();
    const parts = [];
    const ancestors = new Set();

    function reject(reason) {
        failure = reason;
        throw null;
    }

    function append(text) {
        remaining -= encoder.encode(text).length;
        if (remaining < 0) reject('BYTE_LIMIT');
        parts.push(text);
    }

    function quote(text) {
        if (text.length > remaining) reject('BYTE_LIMIT');
        append(JSON.stringify(text));
    }

    function write(value, depth) {
        if (typeof value === 'string') return quote(value);
        if (value === null || typeof value === 'boolean' || Number.isFinite(value)) {
            return append(JSON.stringify(value));
        }
        if (typeof value !== 'object') reject('NOT_JSON');
        if (ancestors.has(value)) reject('CYCLE');
        if (depth >= ${BrowserEvaluation.MAX_DEPTH}) reject('DEPTH_LIMIT');
        const array = Array.isArray(value);
        const proto = Object.getPrototypeOf(value);
        if (!array && proto !== null && proto !== Object.prototype) reject('NOT_JSON');
        if (Object.getOwnPropertySymbols(value).length) reject('NOT_JSON');
        ancestors.add(value);
        append(array ? '[' : '{');
        const keys = Object.keys(value);
        if (array && keys.length !== value.length) reject('NOT_JSON');
        for (let i = 0; i < keys.length; i++) {
            const key = keys[i];
            if (i) append(',');
            if (array) {
                if (key !== String(i)) reject('NOT_JSON');
            } else {
                quote(key);
                append(':');
            }
            const entry = Object.getOwnPropertyDescriptor(value, key);
            if (!entry || !Object.hasOwn(entry, 'value')) reject('NOT_JSON');
            write(entry.value, depth + 1);
        }
        append(array ? ']' : '}');
        ancestors.delete(value);
    }
"""
