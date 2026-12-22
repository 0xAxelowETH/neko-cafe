cmake_minimum_required(VERSION 3.22.1)
project(cliterm C)

# libcliterm: PTY + process creation (JNI).
add_library(cliterm SHARED pty.c)

# libnekoexec: LD_PRELOAD shim that maps /bin, /usr/bin and Linux shebangs to Android paths.
# Not JNI: the shell loads it into every program it starts (see ShellEnvironment.kt).
add_library(nekoexec SHARED neko_exec.c neko_exec_core.c)
target_compile_options(nekoexec PRIVATE -fvisibility=hidden -Wall -Wextra)
# dlsym(RTLD_NEXT): the real posix_spawn / posix_spawnp.
target_link_libraries(nekoexec dl)

# Align ELF segments to 16 KB so the libraries also load on devices
# that use 16 KB memory pages (required since Android 15).
foreach(lib cliterm nekoexec)
    target_link_options(${lib} PRIVATE "-Wl,-z,max-page-size=16384")
endforeach()
