# GNU make: runs Makefiles.
NAME=make
VERSION=4.4.1
DESCRIPTION="GNU make: build automation with Makefiles"
DEPENDS=""
SRC_URL=https://ftp.gnu.org/gnu/make/make-4.4.1.tar.gz
SRC_SHA256=dd16fb1d67bfab79a72f5e8390735c49e3e8e70b4945a15ab1f81ddb78658fb3

build() {
  fetch_source
  # Recipes run with /system/bin/sh (Android has no /bin/sh before Android 10).
  configure_android --disable-nls --without-guile
  sed -i "s|\"/bin/sh\"|\"/system/bin/sh\"|" src/job.c
  grep -q '"/system/bin/sh"' src/job.c
  make -j"$(nproc)"
  make install DESTDIR="$DEST"
}
