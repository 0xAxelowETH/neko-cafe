# Interactive process viewer. (Android only shows the app's own processes.)
NAME=htop
VERSION=3.4.1-1
DESCRIPTION="Interactive process viewer (CPU, memory, your processes)"
DEPENDS="ncurses"
BUILD_AFTER="ncurses"
SRC_URL=https://github.com/htop-dev/htop/releases/download/3.4.1/htop-3.4.1.tar.xz
SRC_SHA256=904f7d4580fc11cffc7e0f06895a4789e0c1c054435752c151e812fead9f6220

build() {
  fetch_source
  # Android 8+ does not let apps read /proc/stat, and htop stopped with "Cannot open
  # /proc/stat". Without it the CPU meters stay at 0 and the boot time comes from
  # sysinfo(); processes, memory and uptime work as usual. (fetch_source gives a fresh tree.)
  grep -q 'neko: no /proc/stat' linux/LinuxMachine.c || patch -p1 <<'PATCH'
--- a/linux/LinuxMachine.c
+++ b/linux/LinuxMachine.c
@@ -22,6 +22,7 @@
 #include <strings.h>
 #include <unistd.h>
 #include <time.h>
+#include <sys/sysinfo.h>
 
 #include "Compat.h"
 #include "CRT.h"
@@ -406,7 +407,7 @@
 
    FILE* file = fopen(PROCSTATFILE, "r");
    if (!file)
-      CRT_fatalError("Cannot open " PROCSTATFILE);
+      return; /* neko: no /proc/stat on Android 8+; the CPU meters stay at 0 */
 
    // Add an extra phantom thread for a later loop
    bool adjCpuIdProcessed[super->existingCPUs+2];
@@ -764,12 +765,13 @@
 
    // Read btime (the kernel boot time, as number of seconds since the epoch)
    FILE* statfile = fopen(PROCSTATFILE, "r");
-   if (statfile == NULL)
-      CRT_fatalError("Cannot open " PROCSTATFILE);
-
    this->boottime = -1;
+   if (statfile == NULL) { /* neko: no /proc/stat on Android 8+; use the uptime instead */
+      struct sysinfo si;
+      this->boottime = sysinfo(&si) == 0 ? (long long) time(NULL) - (long long) si.uptime : 0;
+   }
 
-   while (true) {
+   while (statfile != NULL) {
       char buffer[PROC_LINE_LENGTH + 1];
       if (fgets(buffer, sizeof(buffer), statfile) == NULL)
          break;
@@ -779,7 +781,8 @@
          break;
       CRT_fatalError("Failed to parse btime from " PROCSTATFILE);
    }
-   fclose(statfile);
+   if (statfile != NULL)
+      fclose(statfile);
 
    if (this->boottime == -1)
       CRT_fatalError("No btime in " PROCSTATFILE);
PATCH
  [ "$(grep -c 'neko: no /proc/stat' linux/LinuxMachine.c)" = 2 ] ||
    { echo "htop: the /proc/stat patch did not apply" >&2; return 1; }
  configure_android --enable-unicode --disable-unwind --disable-capabilities \
    --disable-delayacct --disable-sensors --disable-hwloc \
    HTOP_NCURSESW_CONFIG_SCRIPT=false \
    LIBS="-lncursesw" ac_cv_lib_ncursesw_addnwstr=yes \
    ac_cv_header_execinfo_h=no ac_cv_search_backtrace=no # backtrace() is Android 13+ only
  # strchrnul is only declared with _GNU_SOURCE on Android.
  make -j"$(nproc)" CC="$CC $ANDROID_COMPAT -D_GNU_SOURCE"
  make install DESTDIR="$DEST"
}
