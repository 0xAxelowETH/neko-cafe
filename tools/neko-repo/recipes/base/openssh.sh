# OpenSSH client tools: ssh, scp, sftp, ssh-keygen, ssh-agent, ssh-add, ssh-keyscan.
NAME=openssh
VERSION=10.6p2
DESCRIPTION="Secure shell client: ssh, scp, sftp, ssh-keygen, ssh-agent"
DEPENDS=""
BUILD_AFTER="openssl"
SRC_URL=https://cdn.openbsd.org/pub/OpenBSD/OpenSSH/portable/openssh-10.6p2.tar.gz
SRC_SHA256=9ae44872090cf2f06b3cf9ff147e7f16f309671340763ed2f99248398ae29d5b

build() {
  fetch_source
  # Android's passwd entry gives apps a home folder they cannot use (/data). Every
  # getpwuid() for the current user reports $HOME instead, so ~/.ssh is the app's.
  cat > neko_pw.h <<'H'
#include <pwd.h>
#include <string.h>
#include <strings.h>
#include <stdlib.h>
#include <unistd.h>
static inline struct passwd *neko_getpwuid(uid_t uid) {
  struct passwd *pw = (getpwuid)(uid);
  const char *home = getenv("HOME");
  if (pw != NULL && home != NULL && home[0] == '/' && uid == getuid()) pw->pw_dir = (char *) home;
  return pw;
}
#define getpwuid neko_getpwuid
/* getdtablesize() does not exist on Android: the limit on open files. */
/* (sysconf, not getrlimit: <sys/resource.h> brings in select(), which openssh's
   curve25519 code uses as a name of its own.) */
static inline int neko_getdtablesize(void) {
  long n = sysconf(_SC_OPEN_MAX);
  return n > 0 && n < 0x7fffffff ? (int) n : 1024;
}
#define getdtablesize neko_getdtablesize
/* bionic's bzero is a macro; openssh takes its address, so give it a real function. */
#undef bzero
static inline void neko_bzero(void *p, size_t n) { memset(p, 0, n); }
#define bzero neko_bzero
H
  # Android has no DNS resolver API for raw records (res_query and its state), which
  # getrrsetbyname needs. It only serves VerifyHostKeyDNS (SSHFP), so it always fails here.
  cat > openbsd-compat/getrrsetbyname.c <<'C'
#include "includes.h"
#if !defined(HAVE_GETRRSETBYNAME) && !defined(HAVE_LDNS)
#include <stdlib.h>
#include "getrrsetbyname.h"
int getrrsetbyname(const char *hostname, unsigned int rdclass, unsigned int rdtype,
                   unsigned int flags, struct rrsetinfo **res) {
  (void) hostname; (void) rdclass; (void) rdtype; (void) flags;
  *res = NULL;
  return ERRSET_FAIL;
}
void freerrset(struct rrsetinfo *rrset) { free(rrset); }
#endif
C
  # The curve25519 code has a private function named select(); with the headers below
  # forced in, it clashes with the socket select(). Rename the private one.
  sed -i 's/\bselect(/c25519_select(/g' smult_curve25519_ref.c
  grep -q 'c25519_select(' smult_curve25519_ref.c
  configure_android --sysconfdir="$NEKO_PREFIX/etc/ssh" --with-ssl-dir="$DEV" --with-zlib \
    --without-pam --without-selinux --without-kerberos5 --without-libedit \
    --without-security-key-builtin --disable-strip --disable-lastlog --disable-utmp \
    --disable-utmpx --disable-wtmp --disable-wtmpx --disable-pututline --disable-pututxline \
    --with-privsep-path="$NEKO_PREFIX/var/empty" --with-pid-dir="$NEKO_PREFIX/var/run" \
    --with-default-path="$NEKO_PREFIX/bin:/system/bin" \
    ac_cv_func_malloc_0_nonnull=yes ac_cv_func_realloc_0_nonnull=yes \
    ac_cv_func_bzero=yes
  local tools=(ssh scp sftp ssh-keygen ssh-agent ssh-add ssh-keyscan)
  # Both headers are added when compiling only (configure's checks clash with them).
  make -j"$(nproc)" CC="$CC $ANDROID_COMPAT -include $PWD/neko_pw.h" "${tools[@]}"
  local root="$DEST$NEKO_PREFIX"
  mkdir -p "$root/bin" "$root/etc/ssh"
  cp "${tools[@]}" "$root/bin/"
  cp ssh_config "$root/etc/ssh/ssh_config"
}
