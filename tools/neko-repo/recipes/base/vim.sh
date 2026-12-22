# Vim: the text editor.
NAME=vim
VERSION=9.1.1000
DESCRIPTION="Vim text editor"
DEPENDS="ncurses"
BUILD_AFTER="ncurses"
SRC_URL=https://github.com/vim/vim/archive/refs/tags/v9.1.1000.tar.gz
SRC_SHA256=c8ccd457bba5563513ab3e2088ad10d62b982682af9a9278686b48202b8c7697

build() {
  fetch_source
  # configure cannot run test programs when cross-compiling: answer them for Android.
  configure_android --with-features=huge --enable-multibyte --with-tlib=ncursesw \
    --disable-gui --without-x --disable-nls --disable-netbeans --disable-canberra \
    --disable-libsodium --disable-xsmp --disable-selinux --disable-gpm --disable-sysmouse \
    --enable-terminal \
    vim_cv_toupper_broken=no vim_cv_terminfo=yes vim_cv_tgetent=zero \
    vim_cv_getcwd_broken=no vim_cv_stat_ignores_slash=no \
    vim_cv_memmove_handles_overlap=yes vim_cv_bcopy_handles_overlap=yes \
    vim_cv_memcpy_handles_overlap=yes vim_cv_tty_group=world vim_cv_tty_mode=0620 \
    vim_cv_timer_create=no vim_cv_timer_create_works=no
  make -j"$(nproc)" CC="$CC $ANDROID_COMPAT"
  make install DESTDIR="$DEST"
  ln -sf vim "$DEST$NEKO_PREFIX/bin/vi"
  # The tutor in 30 languages and the GUI-only files are not needed here.
  rm -rf "$DEST$NEKO_PREFIX/share/vim/vim91/tutor" "$DEST$NEKO_PREFIX/share/applications" \
    "$DEST$NEKO_PREFIX/share/icons"
}
