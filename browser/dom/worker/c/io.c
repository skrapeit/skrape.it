#include "worker.h"
#include <stdio.h>
#include <sys/resource.h>
#ifdef __APPLE__
int skrape_lockdown(void) { return 1; }
#endif

int skrape_read(int8_t *bytes, int size) {
    return (int)fread(bytes, 1, size, stdin);
}

int skrape_send(const int8_t *bytes, int size) {
    return fwrite(bytes, 1, size, stdout) == (size_t)size && fflush(stdout)==0;
}
