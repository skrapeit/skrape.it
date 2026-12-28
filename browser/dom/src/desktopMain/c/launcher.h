#pragma once
#include "profile.h"
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <signal.h>
#include <spawn.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/wait.h>
#include <unistd.h>
#ifdef __linux__
#include <dlfcn.h>
#define WORKER_TEMP "/tmp/skrape-dom-XXXXXX"
#else
#define WORKER_TEMP "/private/tmp/skrape-dom-XXXXXX"
#endif

typedef struct {
    pid_t pid;
    int channel;
    char directory[sizeof(WORKER_TEMP)];
    char path[sizeof(WORKER_TEMP) + 10];
} DomChild;

static inline void dom_unlink(DomChild *child) {
    if (*child->path) unlink(child->path);
    if (*child->directory) rmdir(child->directory);
    *child->path = *child->directory = 0;
}

// Launch exactly the bytes verified by Kotlin. Never reopen an application-supplied path.
static inline int dom_stage(DomChild *child, const int8_t *image, int size) {
    char directory[] = WORKER_TEMP;
    if (!mkdtemp(directory)) return 0;
    strcpy(child->directory, directory);
    snprintf(child->path, sizeof(child->path), "%s/worker", directory);
    int fd = open(child->path, O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC, 0500);
    if (fd < 0) return 0;
    while (size > 0) {
        ssize_t n = write(fd, image, size);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) break;
        image += n;
        size -= (int)n;
    }
    return close(fd) == 0 && size == 0;
}

static inline int dom_spawn(DomChild *child, int peer) {
    posix_spawn_file_actions_t actions;
    posix_spawnattr_t attr;
    if (posix_spawn_file_actions_init(&actions)) return 0;
    int ok = 0;
    if (posix_spawnattr_init(&attr)) goto free_actions;
    if (posix_spawn_file_actions_adddup2(&actions, peer, STDIN_FILENO) ||
        posix_spawn_file_actions_adddup2(&actions, peer, STDOUT_FILENO) ||
        posix_spawn_file_actions_addopen(&actions, STDERR_FILENO, "/dev/null", O_WRONLY, 0)) goto cleanup;
#ifdef __APPLE__
    if (posix_spawnattr_setflags(&attr, POSIX_SPAWN_CLOEXEC_DEFAULT)) goto cleanup;
    char binding[sizeof(child->path) + 8];
    snprintf(binding, sizeof(binding), "BINARY=%s", child->path);
    char *args[] = {"/usr/bin/sandbox-exec", "-D", binding, "-p", WORKER_PROFILE, child->path, "--session", NULL};
    char *env[] = {"LANG=C", "TZ=UTC", NULL};
#else
    // glibc 2.34+. Never race another application thread opening a descriptor.
    typedef int (*CloseFrom)(posix_spawn_file_actions_t *, int);
    CloseFrom close_from = (CloseFrom)dlsym(RTLD_DEFAULT, "posix_spawn_file_actions_addclosefrom_np");
    if (!close_from || close_from(&actions, 3)) goto cleanup;
    char *args[] = {child->path, "--session", NULL};
    char *env[] = {"LANG=C", "TZ=UTC", "GLIBC_TUNABLES=glibc.pthread.rseq=0", NULL};
#endif
    ok = posix_spawn(&child->pid, args[0], &actions, &attr, args, env) == 0;
cleanup:
    posix_spawnattr_destroy(&attr);
free_actions:
    posix_spawn_file_actions_destroy(&actions);
    return ok;
}

static inline DomChild *dom_start(const int8_t *image, int size) {
    DomChild *child = (DomChild *)calloc(1, sizeof(DomChild));
    if (!child) return NULL;
    int pair[2];
    if (!dom_stage(child, image, size)) goto fail;
#ifdef __APPLE__
    if (socketpair(AF_UNIX, SOCK_STREAM, 0, pair)) goto fail;
    int enabled = 1;
    if (setsockopt(pair[0], SOL_SOCKET, SO_NOSIGPIPE, &enabled, sizeof(enabled)) ||
        fcntl(pair[0], F_SETFD, FD_CLOEXEC) || fcntl(pair[1], F_SETFD, FD_CLOEXEC)) goto close_pair;
#else
    if (socketpair(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0, pair)) goto fail;
#endif
    if (pair[0] <= 2 || pair[1] <= 2 || fcntl(pair[0], F_SETFL, O_NONBLOCK) ||
        !dom_spawn(child, pair[1])) goto close_pair;
    close(pair[1]);
    child->channel = pair[0];
    return child;
close_pair:
    close(pair[0]);
    close(pair[1]);
fail:
    dom_unlink(child);
    free(child);
    return NULL;
}

// One short poll per call. Kotlin owns the deadline and observes coroutine cancellation.
static inline int dom_transfer(DomChild *child, int8_t *data, int length, int sending) {
    struct pollfd fd = {child->channel, sending ? POLLOUT : POLLIN, 0};
    int ready = poll(&fd, 1, 10);
    if (ready <= 0) return ready < 0 && errno != EINTR ? -1 : 0;
#ifdef __APPLE__
    int flags = 0;
#else
    int flags = MSG_NOSIGNAL;
#endif
    ssize_t n = sending ? send(fd.fd, data, length, flags) : read(fd.fd, data, length);
    if (n < 0 && (errno == EINTR || errno == EAGAIN)) return 0;
    return n > 0 ? (int)n : (n == 0 ? -2 : -1);
}

static inline int dom_exit_status(DomChild *child) {
    int status;
    pid_t pid = waitpid(child->pid, &status, WNOHANG);
    if (pid == 0 || (pid < 0 && errno == EINTR)) { usleep(1000); return 0; }
    child->pid = -1;
    return pid > 0 && WIFEXITED(status) && WEXITSTATUS(status) == 0 ? 1 : -1;
}

static inline void dom_stop(DomChild *child) {
    close(child->channel);
    int status;
    pid_t result = -1;
    if (child->pid > 0) do { result = waitpid(child->pid, &status, WNOHANG); } while (result < 0 && errno == EINTR);
    if (result == 0) {
        kill(child->pid, SIGKILL);
        while (waitpid(child->pid, &status, 0) < 0 && errno == EINTR) {}
    }
    dom_unlink(child);
    free(child);
}
