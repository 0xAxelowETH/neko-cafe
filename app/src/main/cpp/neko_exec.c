/*
 * neko-exec: an LD_PRELOAD shim that lets Linux-style programs and scripts run on Android.
 *
 * Android has no /bin or /usr/bin, so a script starting with "#!/usr/bin/env node" or
 * "#!/bin/sh" (everything installed by npm, pip, ...) fails with "No such file or directory".
 * The shell sets LD_PRELOAD to this library; it wraps execve() (and execv, execvp, execvpe,
 * execl, execlp, execle, which newer Android versions no longer route through an
 * interposable execve) and:
 *   - maps a program path in /bin, /usr/bin, ... to $PREFIX/bin or /system/bin, and
 *   - runs scripts whose interpreter lives in such a folder through the mapped interpreter,
 *     just like the kernel would have run them.
 * Everything else goes to the real execve() unchanged. posix_spawn() and posix_spawnp()
 * (used by Rust, Go and others) get the same treatment before the real ones run.
 *
 * This code runs between fork() and exec() of multi-threaded programs, so it only uses
 * async-signal-safe calls (no malloc, no stdio).
 */
#include "neko_exec_core.h"

#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <stdarg.h>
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

extern char **environ;

/* Android libc's default search path, used when PATH is not set (bionic's _PATH_DEFPATH). */
static const char DEFAULT_PATH[] =
    "/product/bin:/apex/com.android.runtime/bin:/apex/com.android.art/bin:/system_ext/bin:"
    "/system/bin:/system/xbin:/odm/bin:/vendor/bin:/vendor/xbin";

static int neko_execve(const char *path, char *const argv[], char *const envp[]) {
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

__attribute__((visibility("default")))
int execve(const char *path, char *const argv[], char *const envp[]) {
    return neko_execve(path, argv, envp);
}

/* A file without a #! line is run by the shell, as libc's execvp() does. */
static int exec_as_script(const char *path, char *const argv[], char *const envp[]) {
    size_t argc = 0;
    while (argv != NULL && argv[argc] != NULL) argc++;
    if (argc > 65536) {
        errno = E2BIG;
        return -1;
    }
    char *new_argv[argc + 2];
    size_t k = 0;
    new_argv[k++] = (char *) "sh";
    new_argv[k++] = (char *) path;
    for (size_t i = 1; i < argc; i++) new_argv[k++] = argv[i];
    new_argv[k] = NULL;
    return real_execve("/system/bin/sh", new_argv, envp);
}

/* Same behavior as Android's libc execvpe(), with every attempt going through neko_execve(). */
__attribute__((visibility("default")))
int execvpe(const char *file, char *const argv[], char *const envp[]) {
    if (file == NULL || file[0] == '\0') {
        errno = ENOENT;
        return -1;
    }
    if (strchr(file, '/') != NULL) {
        neko_execve(file, argv, envp);
        return errno == ENOEXEC ? exec_as_script(file, argv, envp) : -1;
    }

    const char *path_list = getenv("PATH");
    if (path_list == NULL) path_list = DEFAULT_PATH;
    int saw_eacces = 0;
    char candidate[PATH_MAX];
    size_t pos = 0;
    while (neko_path_next(path_list, &pos, file, candidate, sizeof(candidate))) {
        neko_execve(candidate, argv, envp);
        switch (errno) {
            case EISDIR:
            case ELOOP:
            case ENAMETOOLONG:
            case ENOENT:
            case ENOTDIR:
                break;
            case ENOEXEC:
                return exec_as_script(candidate, argv, envp);
            case EACCES:
                saw_eacces = 1;
                break;
            default:
                return -1;
        }
    }
    errno = saw_eacces ? EACCES : ENOENT;
    return -1;
}

__attribute__((visibility("default")))
int execvp(const char *file, char *const argv[]) {
    return execvpe(file, argv, environ);
}

__attribute__((visibility("default")))
int execv(const char *path, char *const argv[]) {
    return neko_execve(path, argv, environ);
}

/* execl* take the arguments as a NULL-terminated list; collect them on the stack. */
#define COLLECT_ARGS(first, ap, out_argv, extra)                         \
    size_t n_args = 1;                                                   \
    va_list count_ap;                                                    \
    va_copy(count_ap, ap);                                               \
    while (va_arg(count_ap, char *) != NULL) n_args++;                   \
    va_end(count_ap);                                                    \
    if (n_args > 65536) {                                                \
        va_end(ap);                                                      \
        errno = E2BIG;                                                   \
        return -1;                                                       \
    }                                                                    \
    char *out_argv[n_args + 1];                                          \
    out_argv[0] = (char *) (first);                                      \
    for (size_t i = 1; i <= n_args; i++) out_argv[i] = va_arg(ap, char *); \
    extra;                                                               \
    va_end(ap)

__attribute__((visibility("default")))
int execl(const char *path, const char *arg0, ...) {
    va_list ap;
    va_start(ap, arg0);
    COLLECT_ARGS(arg0, ap, args, (void) 0);
    return neko_execve(path, args, environ);
}

__attribute__((visibility("default")))
int execlp(const char *file, const char *arg0, ...) {
    va_list ap;
    va_start(ap, arg0);
    COLLECT_ARGS(arg0, ap, args, (void) 0);
    return execvpe(file, args, environ);
}

__attribute__((visibility("default")))
int execle(const char *path, const char *arg0, ...) {
    va_list ap;
    va_start(ap, arg0);
    char **envp;
    COLLECT_ARGS(arg0, ap, args, envp = va_arg(ap, char **));
    return neko_execve(path, args, envp);
}

/*
 * posix_spawn / posix_spawnp. These run in the parent before the child exists, so normal
 * calls are fine here. The option structures are only passed through, so they are declared
 * as void pointers (spawn.h hides these functions below API 28, the app's minimum is 24).
 * Like the real ones, they return an error number instead of setting errno.
 */
typedef int (*spawn_fn)(pid_t *, const char *, const void *, const void *, char *const[], char *const[]);

static int neko_spawn(const char *name, int search, pid_t *pid, const char *path, const void *actions,
                      const void *attr, char *const argv[], char *const envp[]) {
    spawn_fn real = (spawn_fn) dlsym(RTLD_NEXT, name);
    if (real == NULL) return ENOSYS;
    if (path == NULL || path[0] == '\0') return real(pid, path, actions, attr, argv, envp);

    /* posix_spawnp looks a bare name up in PATH; do the same to see what would run. */
    const char *file = path;
    char found[PATH_MAX];
    if (search && strchr(path, '/') == NULL) {
        const char *path_list = getenv("PATH");
        if (path_list == NULL) path_list = DEFAULT_PATH;
        size_t pos = 0;
        int ok = 0;
        while (neko_path_next(path_list, &pos, path, found, sizeof(found))) {
            if (is_runnable(found)) {
                ok = 1;
                break;
            }
        }
        if (!ok) return real(pid, path, actions, attr, argv, envp);
        file = found;
    }

    const char *prefix = getenv("PREFIX");
    char mapped[PATH_MAX];
    const char *target = file;
    if (neko_map_path(prefix, file, mapped, sizeof(mapped), path_exists, is_runnable)) target = mapped;

    char head[512];
    ssize_t n = read_head(target, head, sizeof(head));
    char interp[PATH_MAX], arg[256], interp_mapped[PATH_MAX];
    if (n > 2 && neko_parse_shebang(head, (size_t) n, interp, sizeof(interp), arg, sizeof(arg)) &&
        neko_map_path(prefix, interp, interp_mapped, sizeof(interp_mapped), path_exists, is_runnable)) {
        size_t argc = 0;
        while (argv != NULL && argv[argc] != NULL) argc++;
        if (argc > 65536) return E2BIG;
        char *new_argv[argc + 3];
        size_t k = 0;
        new_argv[k++] = interp_mapped;
        if (arg[0] != '\0') new_argv[k++] = arg;
        new_argv[k++] = (char *) target;
        for (size_t i = 1; i < argc; i++) new_argv[k++] = argv[i];
        new_argv[k] = NULL;
        return real(pid, interp_mapped, actions, attr, new_argv, envp);
    }
    /* Nothing to change: let the real function do exactly what it would have done. */
    if (target == file) return real(pid, path, actions, attr, argv, envp);
    return real(pid, target, actions, attr, argv, envp);
}

__attribute__((visibility("default")))
int posix_spawn(pid_t *pid, const char *path, const void *actions, const void *attr,
                char *const argv[], char *const envp[]) {
    return neko_spawn("posix_spawn", 0, pid, path, actions, attr, argv, envp);
}

__attribute__((visibility("default")))
int posix_spawnp(pid_t *pid, const char *file, const void *actions, const void *attr,
                 char *const argv[], char *const envp[]) {
    return neko_spawn("posix_spawnp", 1, pid, file, actions, attr, argv, envp);
}
