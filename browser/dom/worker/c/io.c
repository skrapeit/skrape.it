#include "worker.h"
#include <stdio.h>
#include <sys/resource.h>
#ifdef __APPLE__
#include <errno.h>
#include <fcntl.h>
#include <unistd.h>

// Confirm sandbox-exec applied the deny-by-default profile before reading input.
int skrape_lockdown(void) {
    int fd = open("/dev/zero", O_WRONLY);
    if (fd >= 0) { close(fd); return 0; }
    return errno == EPERM || errno == EACCES;
}
#endif

int skrape_read(int8_t *bytes, int size) {
    return (int)fread(bytes, 1, size, stdin);
}

int skrape_send(const int8_t *bytes, int size) {
    return fwrite(bytes, 1, size, stdout) == (size_t)size && fflush(stdout)==0;
}
