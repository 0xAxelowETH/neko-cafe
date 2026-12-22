/*
 * neko-exec: an LD_PRELOAD shim that lets Linux-style programs and scripts run on Android.
 *
 * Android has no /bin or /usr/bin, so a script starting with "#!/usr/bin/env node" or
 * "#!/bin/sh" (everything installed by npm, pip, ...) fails with "No such file or directory".
 * The shell sets LD_PRELOAD to this library; it wraps execve() and:
 *   - maps a program path in /bin, /usr/bin, ... to $PREFIX/bin or /system/bin, and
 *   - runs scripts whose interpreter lives in such a folder through the mapped interpreter,
 *     just like the kernel would have run them.
 * Everything else goes to the real execve() unchanged.
 *
 * This code runs between fork() and exec() of multi-threaded programs, so it only uses
 * async-signal-safe calls (no malloc, no stdio).
 */
#include "neko_exec_core.h"

#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <stdlib.h>
#include <string.h>
#include <sys/syscall.h>
#include <unistd.h>

static int real_execve(const char *path, char *const argv[], char *const envp[]) {
    return (int) syscall(__NR_execve, path, argv, envp);
}

static int path_exists(const char *path) {
    return access(path, F_OK) == 0;
}

static int is_runnable(const char *path) {
    return access(path, X_OK) == 0;
}

/* Reads the start of `path` into buf; returns the number of bytes read, or -1. */
static ssize_t read_head(const char *path, char *buf, size_t len) {
    int fd = open(path, O_RDONLY | O_CLOEXEC);
    if (fd < 0) return -1;
    ssize_t n;
    do {
        n = read(fd, buf, len);
    } while (n < 0 && errno == EINTR);
    close(fd);
    return n;
}

__attribute__((visibility("default")))
int execve(const char *path, char *const argv[], char *const envp[]) {
    const char *prefix = getenv("PREFIX");

    char mapped[PATH_MAX];
    const char *target = path;
    if (neko_map_path(prefix, path, mapped, sizeof(mapped), path_exists, is_runnable)) target = mapped;

    char head[512];
    ssize_t n = read_head(target, head, sizeof(head));
    char interp[PATH_MAX], arg[256], interp_mapped[PATH_MAX];
    if (n > 2 && neko_parse_shebang(head, (size_t) n, interp, sizeof(interp), arg, sizeof(arg)) &&
        neko_map_path(prefix, interp, interp_mapped, sizeof(interp_mapped), path_exists, is_runnable)) {
        /* Same argument list the kernel builds for a script: interpreter [arg] script args... */
        size_t argc = 0;
        while (argv != NULL && argv[argc] != NULL) argc++;
        if (argc > 65536) {
            errno = E2BIG;
            return -1;
        }
        char *new_argv[argc + 3];
        size_t k = 0;
        new_argv[k++] = interp_mapped;
        if (arg[0] != '\0') new_argv[k++] = arg;
        new_argv[k++] = (char *) target;
        for (size_t i = 1; i < argc; i++) new_argv[k++] = argv[i];
        new_argv[k] = NULL;
        return real_execve(interp_mapped, new_argv, envp);
    }
    return real_execve(target, argv, envp);
}
