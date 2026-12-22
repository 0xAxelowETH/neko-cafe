/*
 * Unit tests for neko_exec_core.c. They run on any computer with a C compiler:
 *   cc -I app/src/main/cpp app/src/main/cpp/neko_exec_core.c app/src/main/cpp/test/neko_exec_test.c -o t && ./t
 */
#include "neko_exec_core.h"

#include <stdio.h>
#include <string.h>

static int failures = 0;

#define CHECK(cond)                                                     \
    do {                                                                \
        if (!(cond)) {                                                  \
            printf("FAIL %s:%d: %s\n", __FILE__, __LINE__, #cond);      \
            failures++;                                                 \
        }                                                               \
    } while (0)

/* A fake file system. */
static const char *existing[16];

static int fake_exists(const char *path) {
    for (int i = 0; existing[i] != NULL; i++) {
        if (strcmp(existing[i], path) == 0) return 1;
    }
    return 0;
}

static void files(const char *a, const char *b, const char *c) {
    memset(existing, 0, sizeof(existing));
    existing[0] = a;
    existing[1] = b;
    existing[2] = c;
}

static void test_map_path(void) {
    char out[256];
    const char *prefix = "/data/data/com.nekocafe.terminal/files/usr";

    files("/system/bin/env", "/system/bin/sh", NULL);
    CHECK(neko_map_path(prefix, "/usr/bin/env", out, sizeof(out), fake_exists, fake_exists));
    CHECK(strcmp(out, "/system/bin/env") == 0);
    CHECK(neko_map_path(prefix, "/bin/sh", out, sizeof(out), fake_exists, fake_exists));
    CHECK(strcmp(out, "/system/bin/sh") == 0);

    /* A program in $PREFIX/bin wins over /system/bin. */
    files("/data/data/com.nekocafe.terminal/files/usr/bin/bash", "/system/bin/bash", NULL);
    CHECK(neko_map_path(prefix, "/bin/bash", out, sizeof(out), fake_exists, fake_exists));
    CHECK(strcmp(out, "/data/data/com.nekocafe.terminal/files/usr/bin/bash") == 0);
    CHECK(neko_map_path(prefix, "/usr/local/bin/bash", out, sizeof(out), fake_exists, fake_exists));

    /* A real /bin/sh (some devices have one) is left alone. */
    files("/bin/sh", "/system/bin/sh", NULL);
    CHECK(!neko_map_path(prefix, "/bin/sh", out, sizeof(out), fake_exists, fake_exists));

    /* Not found anywhere, other folders, sub folders and relative paths: unchanged. */
    files("/system/bin/sh", NULL, NULL);
    CHECK(!neko_map_path(prefix, "/usr/bin/python3", out, sizeof(out), fake_exists, fake_exists));
    CHECK(!neko_map_path(prefix, "/opt/bin/sh", out, sizeof(out), fake_exists, fake_exists));
    CHECK(!neko_map_path(prefix, "/usr/bin/x/sh", out, sizeof(out), fake_exists, fake_exists));
    CHECK(!neko_map_path(prefix, "/usr/bin/", out, sizeof(out), fake_exists, fake_exists));
    CHECK(!neko_map_path(prefix, "bin/sh", out, sizeof(out), fake_exists, fake_exists));
    CHECK(!neko_map_path(prefix, NULL, out, sizeof(out), fake_exists, fake_exists));

    /* No $PREFIX: only /system/bin is used. */
    files("/system/bin/env", NULL, NULL);
    CHECK(neko_map_path(NULL, "/usr/bin/env", out, sizeof(out), fake_exists, fake_exists));
    CHECK(strcmp(out, "/system/bin/env") == 0);

    /* Output buffer too small: no mapping rather than a cut-off path. */
    CHECK(!neko_map_path(prefix, "/usr/bin/env", out, 5, fake_exists, fake_exists));
}

static void test_parse_shebang(void) {
    char interp[64], arg[64];

    const char *a = "#!/usr/bin/env node\nconsole.log(1)\n";
    CHECK(neko_parse_shebang(a, strlen(a), interp, sizeof(interp), arg, sizeof(arg)));
    CHECK(strcmp(interp, "/usr/bin/env") == 0);
    CHECK(strcmp(arg, "node") == 0);

    const char *b = "#! /bin/sh\necho hi\n";
    CHECK(neko_parse_shebang(b, strlen(b), interp, sizeof(interp), arg, sizeof(arg)));
    CHECK(strcmp(interp, "/bin/sh") == 0);
    CHECK(strcmp(arg, "") == 0);

    /* Everything after the interpreter is one argument, like the kernel does. */
    const char *c = "#!/usr/bin/env -S node --no-warnings  \r\n";
    CHECK(neko_parse_shebang(c, strlen(c), interp, sizeof(interp), arg, sizeof(arg)));
    CHECK(strcmp(arg, "-S node --no-warnings") == 0);

    const char *d = "echo not a script\n";
    CHECK(!neko_parse_shebang(d, strlen(d), interp, sizeof(interp), arg, sizeof(arg)));
    CHECK(!neko_parse_shebang("#!", 2, interp, sizeof(interp), arg, sizeof(arg)));
    CHECK(!neko_parse_shebang("#!\n", 3, interp, sizeof(interp), arg, sizeof(arg)));

    /* A first line longer than what was read is not trusted. */
    const char *e = "#!/usr/bin/env node";
    CHECK(!neko_parse_shebang(e, strlen(e), interp, sizeof(interp), arg, sizeof(arg)));

    /* Interpreter that does not fit. */
    char tiny[4];
    CHECK(!neko_parse_shebang(a, strlen(a), tiny, sizeof(tiny), arg, sizeof(arg)));
}

static void test_path_next(void) {
    char out[64];
    size_t pos = 0;
    const char *list = "/a/bin::/system/bin:";
    CHECK(neko_path_next(list, &pos, "env", out, sizeof(out)) && strcmp(out, "/a/bin/env") == 0);
    CHECK(neko_path_next(list, &pos, "env", out, sizeof(out)) && strcmp(out, "./env") == 0);
    CHECK(neko_path_next(list, &pos, "env", out, sizeof(out)) && strcmp(out, "/system/bin/env") == 0);
    CHECK(neko_path_next(list, &pos, "env", out, sizeof(out)) && strcmp(out, "./env") == 0);
    CHECK(!neko_path_next(list, &pos, "env", out, sizeof(out)));
    CHECK(!neko_path_next(list, &pos, "env", out, sizeof(out))); /* stays finished */

    pos = 0;
    CHECK(neko_path_next("", &pos, "sh", out, sizeof(out)) && strcmp(out, "./sh") == 0);
    CHECK(!neko_path_next("", &pos, "sh", out, sizeof(out)));

    /* An entry that does not fit is skipped, the next one is still tried. */
    char small[16];
    pos = 0;
    CHECK(neko_path_next("/a/very/long/directory:/bin", &pos, "sh", small, sizeof(small)) &&
          strcmp(small, "/bin/sh") == 0);
    CHECK(!neko_path_next("/a/very/long/directory:/bin", &pos, "sh", small, sizeof(small)));
}

int main(void) {
    test_map_path();
    test_parse_shebang();
    test_path_next();
    if (failures == 0) printf("neko_exec_core: all tests passed\n");
    return failures == 0 ? 0 : 1;
}
