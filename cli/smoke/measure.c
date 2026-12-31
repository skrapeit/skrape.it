// Test harness only. Time the child inside the isolation boundary on both hosts.
#include <spawn.h>
#include <stdio.h>
#include <sys/resource.h>
#include <sys/wait.h>
#include <time.h>

extern char **environ;

static double now_ms(void) {
    struct timespec time;
    clock_gettime(CLOCK_MONOTONIC, &time);
    return time.tv_sec * 1000.0 + time.tv_nsec / 1000000.0;
}

int main(void) {
    char *args[] = {"./skrape", "extract", "-", "--css", "main[data-offer='Schwarz – 256 GB'] .now",
                    "--attr", "data-eur-cents", "--type", "uint", "--key", "price", NULL};
    pid_t child;
    int status;
    struct rusage usage;
    double start = now_ms();
    if (posix_spawn(&child, args[0], NULL, NULL, args, environ) != 0) return 70;
    if (wait4(child, &status, 0, &usage) != child || !WIFEXITED(status)) return 70;
    double elapsed = now_ms() - start;
    if (WEXITSTATUS(status)) return WEXITSTATUS(status);

    long peak_kib = usage.ru_maxrss;
#ifdef __APPLE__
    peak_kib /= 1024;
#endif
    // Written after the child's stdout, so the caller can check both lines.
    printf("%.3f %ld\n", elapsed, peak_kib);
}
