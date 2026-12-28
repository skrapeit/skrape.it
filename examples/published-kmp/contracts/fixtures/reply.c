// Trusted test doubles. Exercise the actual transport, including stalls before document input.
#include <unistd.h>
#include <stdio.h>
#include <signal.h>

int main(void) {
#if defined(pause_after_input)
    const char ready[] = "\0\0\0\014skrape-dom/1";
    if (fwrite(ready, 1, sizeof(ready) - 1, stdout) != sizeof(ready) - 1 || fflush(stdout)) return 1;
    // The parent can observe this stop only after it has started sending the document.
    if (getchar() == EOF) return 2;
    raise(SIGSTOP);
#elif defined(incompatible)
    const char reply[] = "\0\0\0\014skrape-dom/0";
#elif defined(malformed)
    const char reply[] = "\0\0\0\014skrape-dom/1\177\377\377\377";
#else
    sleep(20);
    return 0;
#endif
#if defined(incompatible) || defined(malformed)
    if (fwrite(reply, 1, sizeof(reply) - 1, stdout) != sizeof(reply) - 1 || fflush(stdout)) return 1;
    // Keep the channel open so malformed framing cannot be mistaken for an early EOF.
    sleep(20);
#endif
    return 0;
}
