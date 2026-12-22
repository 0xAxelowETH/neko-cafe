# Lua: a small, fast scripting language.
NAME=lua
VERSION=5.4.7
DESCRIPTION="Lua 5.4: a small, fast scripting language (lua, luac)"
DEPENDS=""
SRC_URL=https://www.lua.org/ftp/lua-5.4.7.tar.gz
SRC_SHA256=9fbf5e28ef86c69858f6d3d34eccc32e911c1a28b4120ff3e84aaa70cfbf1e30

build() {
  fetch_source
  # The "linux" target without readline: line editing comes from the terminal.
  make -j"$(nproc)" -C src all CC="$CC" AR="$AR rc" RANLIB="$RANLIB" \
    MYCFLAGS="$CFLAGS -DLUA_USE_LINUX" MYLDFLAGS="$LDFLAGS" MYLIBS="-ldl"
  make install INSTALL_TOP="$DEST$NEKO_PREFIX" INSTALL_MAN="$DEST$NEKO_PREFIX/share/man/man1"
}
