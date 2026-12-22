#pragma once
#include <stdint.h>
int skrape_lockdown(void);
typedef struct ScriptEngine ScriptEngine;
typedef struct ScriptCall ScriptCall;
typedef void (*Dispatch)(void *, ScriptCall *, int);
ScriptEngine *skrape_open(void *owner, Dispatch dispatch, int extended);
void skrape_close(ScriptEngine *);
// A null code pointer selects the built-in QuickJS bootstrap.
const char *skrape_eval(ScriptEngine *, const char *code, int size, const char *filename, int module);
const uint16_t *skrape_arg(ScriptCall *, int index);
int skrape_length(ScriptCall *, int index);
void skrape_answer(ScriptCall *, const uint16_t *text, int length);
void skrape_bytes(ScriptCall *, const int8_t *bytes, int length);
int skrape_read(int8_t *bytes, int size);
int skrape_send(const int8_t *bytes, int size);
