/*
 * Small stand-ins for libc functions that Android's libc lacks, or only has from a newer
 * Android version than the app supports (Android 7, API 24). Recipes that need them add
 * "-include android-compat.h" (use_android_compat in lib.sh).
 */
#ifndef NEKO_ANDROID_COMPAT_H
#define NEKO_ANDROID_COMPAT_H

#include <pthread.h>
#include <pwd.h>
#include <stddef.h>

#if __ANDROID_API__ < 26
/* Listing all users (getpwent, API 26): an app sees no other users anyway. */
static inline struct passwd *neko_getpwent(void) { return NULL; }
static inline void neko_setpwent(void) {}
static inline void neko_endpwent(void) {}
#define getpwent neko_getpwent
#define setpwent neko_setpwent
#define endpwent neko_endpwent

/* Listing all groups (getgrent, API 26). */
#include <grp.h>
static inline struct group *neko_getgrent(void) { return NULL; }
static inline void neko_setgrent(void) {}
static inline void neko_endgrent(void) {}
#define getgrent neko_getgrent
#define setgrent neko_setgrent
#define endgrent neko_endgrent

/* mblen (API 26): the same as mbtowc without storing the character. */
#include <stdlib.h>
static inline int neko_mblen(const char *s, size_t n) { return mbtowc(NULL, s, n); }
#define mblen neko_mblen

/* nl_langinfo (API 26): Neko Cafe always runs in UTF-8. */
#include <langinfo.h>
static inline char *neko_nl_langinfo(nl_item item) { (void) item; return (char *) "UTF-8"; }
#define nl_langinfo neko_nl_langinfo
#endif

/* getdtablesize() does not exist on Android: the limit on open files. */
#include <limits.h>
#include <sys/resource.h>
static inline int neko_getdtablesize(void) {
  struct rlimit r;
  if (getrlimit(RLIMIT_NOFILE, &r) == 0 && r.rlim_cur != RLIM_INFINITY && r.rlim_cur < INT_MAX)
    return (int) r.rlim_cur;
  return 1024;
}
#define getdtablesize neko_getdtablesize

/* Thread cancellation does not exist on Android at all. */
#ifndef PTHREAD_CANCEL_DISABLE
#define PTHREAD_CANCEL_ENABLE 0
#define PTHREAD_CANCEL_DISABLE 1
static inline int neko_pthread_setcancelstate(int state, int *old) {
  (void) state;
  if (old != NULL) *old = PTHREAD_CANCEL_ENABLE;
  return 0;
}
#define pthread_setcancelstate neko_pthread_setcancelstate
#endif

#endif
