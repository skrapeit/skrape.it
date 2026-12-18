// Linux ARM64 and x86-64. Install a process-wide allowlist before receiving a document.
#define _GNU_SOURCE
#include "worker.h"
#include <errno.h>
#include <linux/audit.h>
#include <linux/filter.h>
#include <linux/seccomp.h>
#include <stddef.h>
#include <stdlib.h>
#include <sys/prctl.h>
#include <sys/resource.h>
#include <sys/syscall.h>
#include <unistd.h>
#if defined(__aarch64__)
#define WORKER_ARCH AUDIT_ARCH_AARCH64
#elif defined(__x86_64__) && !defined(__ILP32__)
#define WORKER_ARCH AUDIT_ARCH_X86_64
#else
#error No syscall filter defined for this ABI.
#endif

#define ALLOW(call) BPF_JUMP(BPF_JMP|BPF_JEQ|BPF_K, __NR_##call, 0, 1), \
                    BPF_STMT(BPF_RET|BPF_K, SECCOMP_RET_ALLOW)

int skrape_lockdown(void) {
    struct rlimit cpu = {5, 5}, core = {0, 0}, space = {1536ULL<<20, 1536ULL<<20};
    if (setrlimit(RLIMIT_CORE, &core) || setrlimit(RLIMIT_CPU, &cpu) || setrlimit(RLIMIT_AS,&space)) return 0;
    struct sock_filter rules[] = {
        BPF_STMT(BPF_LD|BPF_W|BPF_ABS, offsetof(struct seccomp_data, arch)),
        BPF_JUMP(BPF_JMP|BPF_JEQ|BPF_K, WORKER_ARCH, 1, 0),
        BPF_STMT(BPF_RET|BPF_K, SECCOMP_RET_KILL),
        BPF_STMT(BPF_LD|BPF_W|BPF_ABS, offsetof(struct seccomp_data, nr)),
        ALLOW(read), ALLOW(write), ALLOW(readv), ALLOW(writev), ALLOW(close),
        ALLOW(fstat), ALLOW(lseek), ALLOW(brk), ALLOW(mmap), ALLOW(munmap),
        ALLOW(madvise), ALLOW(mprotect), ALLOW(mremap), ALLOW(futex), ALLOW(sched_yield),
        ALLOW(clock_gettime), ALLOW(clock_nanosleep), ALLOW(gettimeofday), ALLOW(nanosleep),
        ALLOW(getpid), ALLOW(gettid), ALLOW(getrusage), ALLOW(getrandom),
        ALLOW(rt_sigaction), ALLOW(rt_sigprocmask), ALLOW(rt_sigreturn), ALLOW(sigaltstack),
        ALLOW(exit), ALLOW(exit_group),
        BPF_STMT(BPF_RET|BPF_K, SECCOMP_RET_ERRNO | EPERM)
    };
    struct sock_fprog program = {sizeof(rules) / sizeof(*rules), rules};
    if (prctl(PR_SET_NO_NEW_PRIVS,1,0,0,0)) return 0;
    return syscall(SYS_seccomp, SECCOMP_SET_MODE_FILTER, SECCOMP_FILTER_FLAG_TSYNC, &program)==0;
}
