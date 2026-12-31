#pragma once
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <poll.h>
#include <signal.h>
#include <spawn.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/stat.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>
#ifdef __APPLE__
#include <mach-o/dyld.h>
#else
#include <dirent.h>
#endif

typedef struct {
    pid_t pid;
    int input, output;
    int64_t deadline;
} ProbeChild;

static inline int64_t probe_now(void) {
    struct timespec now;
    if (clock_gettime(CLOCK_MONOTONIC, &now)) return -1;
    return (int64_t)now.tv_sec * 1000 + now.tv_nsec / 1000000;
}

// Reject accidental invocation as a command. The actual isolation boundary is
// sandbox-exec on macOS and the renderer's mandatory seccomp filter on Linux.
static inline int probe_channel(void) {
    struct stat input, output;
    if (!getenv("SKRAPE_DEMO_CHILD") || fstat(0, &input) || fstat(1, &output) ||
        !S_ISFIFO(input.st_mode) || !S_ISFIFO(output.st_mode)) return 0;
#ifdef __APPLE__
    // The existing profile denies opening this normally writable device for writing.
    int fd = open("/dev/zero", O_WRONLY);
    if (fd >= 0) { close(fd); return 0; }
    if (errno != EPERM && errno != EACCES) return 0;
#endif
    return 1;
}

#ifdef __linux__
static inline int probe_close_extra(posix_spawn_file_actions_t *actions) {
    DIR *fds = opendir("/proc/self/fd");
    if (!fds) return -1;
    int failed = 0;
    for (;;) {
        errno = 0;
        struct dirent *entry = readdir(fds);
        if (!entry) { failed = errno; break; }
        int fd = atoi(entry->d_name);
        if (fd > 2 && fd != dirfd(fds) && posix_spawn_file_actions_addclose(actions, fd)) {
            failed = 1;
            break;
        }
    }
    closedir(fds);
    return failed;
}
#endif

// Launch by executable identity, independent of PATH, argv[0] and the working directory.
static inline int probe_start(ProbeChild *child, const char *profile) {
    char *env[] = {"LANG=C", "TZ=UTC", "SKRAPE_DEMO_CHILD=1", "GLIBC_TUNABLES=glibc.pthread.rseq=0", NULL};
#ifdef __APPLE__
    char raw[PATH_MAX], path[PATH_MAX], binding[PATH_MAX + 8];
    uint32_t size = sizeof(raw);
    if (_NSGetExecutablePath(raw, &size) || !realpath(raw, path)) return 0;
    snprintf(binding, sizeof(binding), "BINARY=%s", path);
    char *args[] = {"/usr/bin/sandbox-exec", "-D", binding, "-p", (char *)profile, path, "--dom-worker", NULL};
#else
    char *args[] = {"/proc/self/exe", "--dom-worker", NULL};
#endif
    int to[2], from[2], ok = 0;
    posix_spawn_file_actions_t actions;
    posix_spawnattr_t attr;
    if (signal(SIGPIPE, SIG_IGN) == SIG_ERR || pipe(to)) return 0;
    if (pipe(from)) { close(to[0]); close(to[1]); return 0; }
    if (to[0] <= 2 || to[1] <= 2 || from[0] <= 2 || from[1] <= 2 ||
        fcntl(to[1], F_SETFL, O_NONBLOCK) || fcntl(from[0], F_SETFL, O_NONBLOCK) ||
        posix_spawn_file_actions_init(&actions)) goto finish;
    if (posix_spawnattr_init(&attr)) goto free_actions;
    if (posix_spawn_file_actions_adddup2(&actions, to[0], STDIN_FILENO) ||
        posix_spawn_file_actions_adddup2(&actions, from[1], STDOUT_FILENO) ||
        posix_spawn_file_actions_addopen(&actions, STDERR_FILENO, "/dev/null", O_WRONLY, 0)) goto free_attr;
#ifdef __APPLE__
    if (posix_spawnattr_setflags(&attr, POSIX_SPAWN_CLOEXEC_DEFAULT)) goto free_attr;
#else
    if (probe_close_extra(&actions)) goto free_attr;
#endif
    int64_t start = probe_now();
    if (start < 0 || posix_spawn(&child->pid, args[0], &actions, &attr, args, env)) goto free_attr;
    child->input = from[0];
    child->output = to[1];
    child->deadline = start + 5000;
    ok = 1;
free_attr:
    posix_spawnattr_destroy(&attr);
free_actions:
    posix_spawn_file_actions_destroy(&actions);
finish:
    close(to[0]);
    close(from[1]);
    if (!ok) { close(to[1]); close(from[0]); }
    return ok;
}

// Bound partial reads and writes by one wall-clock deadline, including worker startup.
static inline int probe_transfer(ProbeChild *child, int8_t *bytes, int length, int sending) {
    struct pollfd fd = {sending ? child->output : child->input, sending ? POLLOUT : POLLIN, 0};
    while (length > 0) {
        int64_t now = probe_now();
        if (now < 0 || now >= child->deadline) return 0;
        int ready = poll(&fd, 1, (int)(child->deadline - now));
        if (ready < 0 && errno == EINTR) continue;
        if (ready <= 0) return 0;
        ssize_t n = sending ? write(fd.fd, bytes, length) : read(fd.fd, bytes, length);
        if (n < 0 && (errno == EINTR || errno == EAGAIN)) continue;
        if (n <= 0) return 0;
        bytes += n;
        length -= (int)n;
    }
    return 1;
}

static inline int probe_finish(ProbeChild *child, int expect_exit) {
    close(child->input);
    close(child->output);
    int status;
    while (expect_exit) {
        pid_t rc = waitpid(child->pid, &status, WNOHANG);
        if (rc == child->pid) return WIFEXITED(status) && WEXITSTATUS(status) == 0;
        if (rc < 0 && errno != EINTR) return 0;
        int64_t now = probe_now();
        if (now < 0 || now >= child->deadline) break;
        usleep(1000);
    }
    kill(child->pid, SIGKILL);
    while (waitpid(child->pid, &status, 0) < 0 && errno == EINTR) {}
    return 0;
}
