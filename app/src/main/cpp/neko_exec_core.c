/*
 * Pure helpers of the neko-exec shim. Only plain string handling is used here (no malloc,
 * no stdio), because the shim runs between fork() and exec() in multi-threaded programs.
 */
#include "neko_exec_core.h"

#include <string.h>

static const char *const LINUX_DIRS[] = {
    "/usr/local/bin/", "/usr/bin/", "/usr/sbin/", "/bin/", "/sbin/",
};

/* Writes a + b into out; returns 0 if it does not fit. */
static int join(char *out, size_t out_len, const char *a, const char *b) {
    size_t la = strlen(a), lb = strlen(b);
    if (la + lb + 1 > out_len) return 0;
    memcpy(out, a, la);
    memcpy(out + la, b, lb + 1);
    return 1;
}

int neko_map_path(const char *prefix, const char *path, char *out, size_t out_len,
                  neko_exists_fn path_exists, neko_exists_fn is_runnable) {
    if (path == NULL || path[0] != '/') return 0;

    const char *name = NULL;
    for (size_t i = 0; i < sizeof(LINUX_DIRS) / sizeof(LINUX_DIRS[0]); i++) {
        size_t len = strlen(LINUX_DIRS[i]);
        if (strncmp(path, LINUX_DIRS[i], len) == 0) {
            name = path + len;
            break;
        }
    }
    /* Only a direct program name: "/usr/bin/env", not "/usr/bin/x/y" or "/usr/bin/". */
    if (name == NULL || name[0] == '\0' || strchr(name, '/') != NULL) return 0;
    if (path_exists(path)) return 0; /* a real /bin/... (some devices have one) wins */

    char candidate[4096];
    if (prefix != NULL && prefix[0] == '/') {
        char bin[4096];
        if (join(bin, sizeof(bin), prefix, "/bin/") && join(candidate, sizeof(candidate), bin, name) &&
            is_runnable(candidate)) {
            return join(out, out_len, candidate, "");
        }
    }
    if (join(candidate, sizeof(candidate), "/system/bin/", name) && is_runnable(candidate)) {
        return join(out, out_len, candidate, "");
    }
    return 0;
}

int neko_parse_shebang(const char *buf, size_t n, char *interp, size_t interp_len,
                       char *arg, size_t arg_len) {
    if (n < 3 || buf[0] != '#' || buf[1] != '!' || interp_len == 0 || arg_len == 0) return 0;

    size_t i = 2;
    while (i < n && (buf[i] == ' ' || buf[i] == '\t')) i++;

    size_t start = i;
    while (i < n && buf[i] != ' ' && buf[i] != '\t' && buf[i] != '\n' && buf[i] != '\r' && buf[i] != '\0') i++;
    size_t len = i - start;
    if (len == 0 || len + 1 > interp_len) return 0;
    memcpy(interp, buf + start, len);
    interp[len] = '\0';

    while (i < n && (buf[i] == ' ' || buf[i] == '\t')) i++;
    start = i;
    while (i < n && buf[i] != '\n' && buf[i] != '\0') i++;
    len = i - start;
    /* Trailing spaces, tabs and a Windows line ending are not part of the argument. */
    while (len > 0 && (buf[start + len - 1] == ' ' || buf[start + len - 1] == '\t' ||
                       buf[start + len - 1] == '\r')) {
        len--;
    }
    if (len + 1 > arg_len) return 0;
    memcpy(arg, buf + start, len);
    arg[len] = '\0';

    /* The whole first line must have been seen, otherwise the argument may be cut short. */
    if (i >= n) return 0;
    return 1;
}

int neko_path_next(const char *path_list, size_t *pos, const char *file, char *out, size_t out_len) {
    const size_t done = (size_t) -1;
    size_t file_len = strlen(file);
    while (*pos != done) {
        size_t start = *pos, end = start;
        while (path_list[end] != '\0' && path_list[end] != ':') end++;
        *pos = path_list[end] == '\0' ? done : end + 1;

        const char *dir = path_list + start;
        size_t dir_len = end - start;
        if (dir_len == 0) { /* empty entry: the current directory, as in a shell */
            dir = ".";
            dir_len = 1;
        }
        if (dir_len + 1 + file_len + 1 > out_len) continue;
        memcpy(out, dir, dir_len);
        out[dir_len] = '/';
        memcpy(out + dir_len + 1, file, file_len + 1);
        return 1;
    }
    return 0;
}
