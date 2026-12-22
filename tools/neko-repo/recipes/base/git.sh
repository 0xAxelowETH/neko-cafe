# Version control.
NAME=git
VERSION=2.52.0
DESCRIPTION="Version control: clone, commit, push and pull repositories"
DEPENDS="ca-certificates less"
BUILD_AFTER="curl openssl"
SRC_URL=https://mirrors.edge.kernel.org/pub/software/scm/git/git-2.52.0.tar.xz
SRC_SHA256=3cd8fee86f69a949cb610fee8cd9264e6873d07fa58411f6060b3d62729ed7c5

build() {
  fetch_source
  # Android's libc already contains pthread and clock functions (no -lpthread / -lrt), and
  # iconv only exists from Android 9.
  local opts=(
    prefix="$NEKO_PREFIX" CC="$CC" AR="$AR" RANLIB="$RANLIB"
    CFLAGS="$CFLAGS $CPPFLAGS $ANDROID_COMPAT" LDFLAGS="$LDFLAGS"
    uname_S=Linux uname_M="$ARCH" uname_O=Android
    PTHREAD_LIBS= NEEDS_LIBRT= NO_ICONV=YesPlease NO_GETTEXT=YesPlease NO_TCLTK=YesPlease
    NO_PERL=YesPlease NO_PYTHON=YesPlease NO_EXPAT=YesPlease
    # Android's passwd entries have no gecos (full name) field: git crashed reading it.
    NO_GECOS_IN_PWENT=YesPlease
    INSTALL_SYMLINKS=YesPlease SKIP_DASHED_BUILT_INS=YesPlease
    CURLDIR="$DEV" CURL_LDFLAGS="-L$DEV/lib -lcurl -lssl -lcrypto -lz"
    OPENSSLDIR="$DEV"
    # The build runs its generator scripts with SHELL_PATH, so it must exist here. On the
    # device /bin/sh is reached through the exec shim (and exists from Android 10 on);
    # installed scripts are switched to /system/bin/sh below.
    SHELL_PATH=/bin/sh
    DEFAULT_PAGER=less DEFAULT_EDITOR=nano
    # sync_file_range (Android 8) and getrandom (Android 9) are newer than Android 7.
    HAVE_SYNC_FILE_RANGE= CSPRNG_METHOD=arc4random
  )
  make -j"$(nproc)" "${opts[@]}" all
  make "${opts[@]}" DESTDIR="$DEST" install
  { grep -rlI '^#!/bin/sh' "$DEST$NEKO_PREFIX/libexec/git-core" "$DEST$NEKO_PREFIX/share/git-core" 2>/dev/null || true; } |
    xargs -r sed -i '1s|^#!/bin/sh|#!/system/bin/sh|'
  rm -rf "$DEST$NEKO_PREFIX/share/gitweb" "$DEST$NEKO_PREFIX/share/perl5" \
    "$DEST$NEKO_PREFIX/share/git-gui" "$DEST$NEKO_PREFIX/share/gitk"
}
