# rsync: fast file copying and syncing, also over ssh.
NAME=rsync
VERSION=3.4.1
DESCRIPTION="rsync: fast copying and syncing of files, locally or over ssh"
DEPENDS="openssh"
SRC_URL=https://download.samba.org/pub/rsync/src/rsync-3.4.1.tar.gz
SRC_SHA256=2924bcb3a1ed8b551fc101f740b9f0fe0a202b115027647cf69850d65fd88c52

build() {
  fetch_source
  configure_android --disable-openssl --disable-xxhash --disable-zstd --disable-lz4 \
    --disable-md2man --disable-locale --disable-roll-simd --disable-md5-asm --disable-roll-asm --disable-acl-support --disable-xattr-support \
    --with-included-popt --with-included-zlib --with-rsh=ssh \
    rsync_cv_HAVE_GETTIMEOFDAY_TZ=yes rsync_cv_HAVE_SOCKETPAIR=yes rsync_cv_HAVE_SECURE_MKSTEMP=yes \
    rsync_cv_HAVE_C99_VSNPRINTF=yes rsync_cv_can_hardlink_symlink=no rsync_cv_can_hardlink_special=no
  make -j"$(nproc)" CC="$CC $ANDROID_COMPAT"
  make install DESTDIR="$DEST"
}
