# The GNU Bourne Again shell. When it is installed, new sessions start bash.
NAME=bash
VERSION=5.3
DESCRIPTION="GNU Bourne Again shell (new sessions use it once installed)"
DEPENDS="ncurses"
BUILD_AFTER="ncurses"
SRC_URL=https://ftp.gnu.org/gnu/bash/bash-5.3.tar.gz
SRC_SHA256=0d5cd86965f869a26cf64f4b71be7b96f90a3ba8b3d74e27e8e9d9d5550f31ba

build() {
  fetch_source
  CPPFLAGS="$CPPFLAGS -DSYS_BASHRC='\"$NEKO_PREFIX/etc/bash.bashrc\"' -DSYS_BASH_LOGOUT='\"$NEKO_PREFIX/etc/bash.bash_logout\"'"
  CPPFLAGS="$CPPFLAGS -DDEFAULT_PATH_VALUE='\"$NEKO_PREFIX/bin:/system/bin:/system/xbin\"'"
  CPPFLAGS="$CPPFLAGS -DSTANDARD_UTILS_PATH='\"$NEKO_PREFIX/bin:/system/bin:/system/xbin\"'"
  export CPPFLAGS
  # Helper programs that run on the build machine: newer gcc defaults to C23, where bool is
  # a keyword and bash's own "typedef ... bool" no longer compiles.
  export CC_FOR_BUILD=gcc CFLAGS_FOR_BUILD="-O2 -std=gnu17"
  # Answers for checks that cannot run while cross-compiling.
  configure_android \
    --without-bash-malloc --enable-readline --with-curses --disable-nls --enable-multibyte \
    bash_cv_termcap_lib=libncurses bash_cv_job_control_missing=present bash_cv_sys_siglist=yes \
    bash_cv_func_sigsetjmp=present bash_cv_unusable_rtsigs=no bash_cv_getcwd_malloc=yes \
    bash_cv_dev_fd=standard bash_cv_dev_stdin=present bash_cv_func_ctype_nonascii=no \
    bash_cv_wcwidth_broken=no bash_cv_printf_a_format=yes bash_cv_must_reinstall_sighandlers=no \
    bash_cv_func_strcoll_broken=no bash_cv_fnmatch_equiv_fallback=yes
  make -j"$(nproc)" CC="$CC $ANDROID_COMPAT"
  make install DESTDIR="$DEST" CC="$CC $ANDROID_COMPAT"
  rm -rf "$DEST$NEKO_PREFIX/bin/bashbug" "$DEST$NEKO_PREFIX/lib/bash" "$DEST$NEKO_PREFIX/share/locale"
  mkdir -p "$DEST$NEKO_PREFIX/etc"
  cp "$HERE/files/bash.bashrc" "$DEST$NEKO_PREFIX/etc/bash.bashrc"
}
