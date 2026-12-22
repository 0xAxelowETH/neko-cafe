/*
 * Native part: creates a pseudo-terminal (PTY) and runs a shell inside it.
 * With a PTY, programs like the shell, vi, top, etc. believe they run in a real terminal.
 */
#include <jni.h>
#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/resource.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <termios.h>
#include <unistd.h>

static void throw_runtime(JNIEnv *env, const char *msg) {
    jclass cls = (*env)->FindClass(env, "java/lang/RuntimeException");
    if (cls != NULL) (*env)->ThrowNew(env, cls, msg);
}

/*
 * A Java string as standard UTF-8. (GetStringUTFChars gives "modified UTF-8", which writes
 * characters outside the BMP, such as emoji, as two 3-byte halves that programs reject.)
 */
static char *dup_jstring(JNIEnv *env, jstring s) {
    if (s == NULL) return strdup("");
    jclass string_class = (*env)->FindClass(env, "java/lang/String");
    if (string_class == NULL) return NULL;
    jmethodID get_bytes = (*env)->GetMethodID(env, string_class, "getBytes", "(Ljava/lang/String;)[B");
    jstring charset = (*env)->NewStringUTF(env, "UTF-8");
    jbyteArray bytes = get_bytes && charset ? (jbyteArray) (*env)->CallObjectMethod(env, s, get_bytes, charset) : NULL;
    char *copy = NULL;
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
    } else if (bytes != NULL) {
        jsize n = (*env)->GetArrayLength(env, bytes);
        copy = malloc((size_t) n + 1);
        if (copy != NULL) {
            (*env)->GetByteArrayRegion(env, bytes, 0, n, (jbyte *) copy);
            copy[n] = '\0';
        }
    }
    if (bytes != NULL) (*env)->DeleteLocalRef(env, bytes);
    if (charset != NULL) (*env)->DeleteLocalRef(env, charset);
    (*env)->DeleteLocalRef(env, string_class);
    return copy;
}

static char **to_c_array(JNIEnv *env, jobjectArray arr) {
    jsize n = arr ? (*env)->GetArrayLength(env, arr) : 0;
    char **out = calloc((size_t) n + 1, sizeof(char *));
    if (out == NULL) return NULL;
    for (jsize i = 0; i < n; i++) {
        jstring s = (jstring) (*env)->GetObjectArrayElement(env, arr, i);
        out[i] = dup_jstring(env, s);
        if (s != NULL) (*env)->DeleteLocalRef(env, s);
        if (out[i] == NULL) { /* out of memory: give up rather than pass a shortened list */
            for (jsize j = 0; j < i; j++) free(out[j]);
            free(out);
            return NULL;
        }
    }
    out[n] = NULL;
    return out;
}

static void free_c_array(char **arr) {
    if (arr == NULL) return;
    for (char **p = arr; *p != NULL; p++) free(*p);
    free(arr);
}

/* write() a whole C string; async-signal-safe. */
static void write_str(int fd, const char *s) {
    if (s == NULL) return;
    size_t len = strlen(s);
    while (len > 0) {
        ssize_t n = write(fd, s, len);
        if (n <= 0) {
            if (n < 0 && errno == EINTR) continue;
            return;
        }
        s += n;
        len -= (size_t) n;
    }
}

/*
 * Closes every file descriptor above 2; async-signal-safe (used between fork and exec).
 * close_range() would be faster, but Android's seccomp filter only allows it on newer
 * versions and kills the process on older ones, so plain close() is used.
 */
static void close_inherited_fds(int max_fd) {
    for (int fd = 3; fd < max_fd; fd++) close(fd);
}

JNIEXPORT jint JNICALL
Java_com_nekocafe_terminal_Pty_createSubprocess(JNIEnv *env, jclass clazz, jstring jcmd, jstring jcwd,
                                              jobjectArray jargs, jobjectArray jenv,
                                              jintArray jpid, jint rows, jint cols) {
    (void) clazz;
    int ptm = open("/dev/ptmx", O_RDWR | O_CLOEXEC);
    if (ptm < 0) {
        throw_runtime(env, "Cannot open /dev/ptmx");
        return -1;
    }

    char devname[64];
    if (grantpt(ptm) != 0 || unlockpt(ptm) != 0 || ptsname_r(ptm, devname, sizeof(devname)) != 0) {
        close(ptm);
        throw_runtime(env, "Failed to set up the pseudo-terminal");
        return -1;
    }

    struct termios tios;
    if (tcgetattr(ptm, &tios) == 0) {
        tios.c_iflag |= IUTF8;
        tios.c_iflag &= ~(IXON | IXOFF);
        tcsetattr(ptm, TCSANOW, &tios);
    }
    struct winsize sz = {.ws_row = (unsigned short) rows, .ws_col = (unsigned short) cols};
    ioctl(ptm, TIOCSWINSZ, &sz);

    /* All string conversions happen BEFORE fork(). */
    char *cmd = dup_jstring(env, jcmd);
    char *cwd = dup_jstring(env, jcwd);
    char **argv = to_c_array(env, jargs);
    char **envp = to_c_array(env, jenv);
    if (cmd == NULL || cwd == NULL || argv == NULL || envp == NULL || cmd[0] != '/') {
        free(cmd);
        free(cwd);
        free_c_array(argv);
        free_c_array(envp);
        close(ptm);
        throw_runtime(env, "Invalid shell command (out of memory, or not an absolute path)");
        return -1;
    }

    struct rlimit lim;
    /* Highest fd the app can have open (32768 on Android), capped to keep the close loop short. */
    int max_fd = 65536;
    if (getrlimit(RLIMIT_NOFILE, &lim) == 0 && lim.rlim_cur != RLIM_INFINITY && lim.rlim_cur < 65536) {
        max_fd = (int) lim.rlim_cur;
    }

    pid_t pid = fork();
    if (pid < 0) {
        free(cmd);
        free(cwd);
        free_c_array(argv);
        free_c_array(envp);
        close(ptm);
        throw_runtime(env, "fork() failed");
        return -1;
    }

    if (pid > 0) {
        jint p = (jint) pid;
        (*env)->SetIntArrayRegion(env, jpid, 0, 1, &p);
        free(cmd);
        free(cwd);
        free_c_array(argv);
        free_c_array(envp);
        return ptm;
    }

    /* ---- Child process ---- */
    sigset_t all;
    sigfillset(&all);
    sigprocmask(SIG_UNBLOCK, &all, NULL);
    for (int s = 1; s < 32; s++) signal(s, SIG_DFL);

    close(ptm);
    setsid();

    int pts = open(devname, O_RDWR);
    if (pts < 0) _exit(1);
    ioctl(pts, TIOCSCTTY, 0);
    dup2(pts, 0);
    dup2(pts, 1);
    dup2(pts, 2);

    /*
     * Between fork() and exec() only async-signal-safe calls are used: the app has many
     * threads, and one of them may have held a lock (e.g. inside malloc) at the moment of
     * fork(), which would deadlock the child on opendir(), putenv() or snprintf().
     */
    close_inherited_fds(max_fd);

    if (chdir(cwd) != 0) {
        /* Keep going in the current directory. */
    }

    /* cmd is an absolute path; envp was prepared before fork(). */
    execve(cmd, argv, envp);

    int err = errno;
    write_str(2, "Failed to run '");
    write_str(2, cmd);
    write_str(2, "': ");
    write_str(2, strerror(err));
    write_str(2, "\r\n");
    _exit(127);
}

JNIEXPORT void JNICALL
Java_com_nekocafe_terminal_Pty_setWindowSize(JNIEnv *env, jclass clazz, jint fd, jint rows, jint cols) {
    (void) env;
    (void) clazz;
    struct winsize sz = {.ws_row = (unsigned short) rows, .ws_col = (unsigned short) cols};
    ioctl(fd, TIOCSWINSZ, &sz);
}

JNIEXPORT jint JNICALL
Java_com_nekocafe_terminal_Pty_waitFor(JNIEnv *env, jclass clazz, jint pid) {
    (void) env;
    (void) clazz;
    int status;
    while (waitpid(pid, &status, 0) < 0) {
        if (errno != EINTR) return -1;
    }
    if (WIFEXITED(status)) return WEXITSTATUS(status);
    if (WIFSIGNALED(status)) return -WTERMSIG(status);
    return 0;
}

/*
 * Ends the process at once with the given exit code, without running exit handlers.
 * Used by the package commands (NekoCli under app_process): on Android 10 the runtime's
 * own exit handlers can abort or crash after the work is done, turning success into a
 * failed exit code. Everything has been flushed and written by then.
 */
JNIEXPORT void JNICALL
Java_com_nekocafe_terminal_pkg_NekoCli_exitNow(JNIEnv *env, jclass clazz, jint code) {
    (void) env;
    (void) clazz;
    _exit(code);
}
