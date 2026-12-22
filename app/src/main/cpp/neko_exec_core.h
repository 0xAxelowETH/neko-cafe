/*
 * Pure helpers of the neko-exec shim (no system calls besides the injected `exists`),
 * so they can be unit tested on any computer.
 */
#ifndef NEKO_EXEC_CORE_H
#define NEKO_EXEC_CORE_H

#include <stddef.h>

/* Returns non-zero if `path` exists (for map_path: as a file that can be run). */
typedef int (*neko_exists_fn)(const char *path);

/*
 * Android has no /bin or /usr/bin. If `path` is in one of the classic Linux program folders
 * (/bin, /usr/bin, /usr/local/bin, /sbin, /usr/sbin) and does not exist, the program of the
 * same name is looked up in `prefix`/bin, then in /system/bin.
 * Returns 1 and writes the replacement to `out` if one was found, 0 if `path` stays as it is.
 */
int neko_map_path(const char *prefix, const char *path, char *out, size_t out_len,
                  neko_exists_fn path_exists, neko_exists_fn is_runnable);

/*
 * Parses a "#!interpreter [argument]" line at the start of `buf` (n bytes, like the kernel
 * does: everything after the interpreter is one single argument).
 * Returns 1 if `buf` starts with a shebang that fits the buffers, 0 otherwise.
 * `arg` is set to "" when there is no argument.
 */
int neko_parse_shebang(const char *buf, size_t n, char *interp, size_t interp_len,
                       char *arg, size_t arg_len);

#endif
