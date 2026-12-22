cmake_minimum_required(VERSION 3.22.1)
project(cliterm C)

add_library(cliterm SHARED pty.c)

# Align ELF segments to 16 KB so the library also loads on devices
# that use 16 KB memory pages (required since Android 15).
target_link_options(cliterm PRIVATE "-Wl,-z,max-page-size=16384")
