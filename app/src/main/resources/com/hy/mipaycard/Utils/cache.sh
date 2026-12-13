# Invoked with fixed operations and shell-quoted arguments by CacheAccess.
# Keep stdout exclusively for records or image bytes.
export LC_ALL=C
umask 077
# Android mksh marks its extra file descriptors close-on-exec. Address the shell that owns them.
fds=/proc/$$/fd

enter() {
    cd -P "$1" || exit 42
    base=$(pwd -P) || exit 42
    rel=$2
    while [ -n "$rel" ]; do
        part=${rel%%/*}
        [ -x . ] || exit 42
        [ ! -L "./$part" ] || exit 46
        [ -e "./$part" ] || exit 41
        [ -d "./$part" ] || exit 42
        if ! cd -P "./$part"; then
            [ "$rel" != "$part" ] || exit 40
            exit 42
        fi
        base="$base/$part"
        [ "$(pwd -P)" = "$base" ] || exit 46
        [ "$rel" != "$part" ] || break
        rel=${rel#*/}
    done
    [ -r . ] && [ -x . ] || exit 40
}

entries() {
    find . -maxdepth 1 -type f -name '*.0' -print0 || exit 40
}

open_image() {
    file="./$1"
    [ ! -L "$file" ] && [ -f "$file" ] || exit 46
    [ -r "$file" ] || exit 44
    exec 3<"$file" || exit 44
    fd="$fds/3"
    [ "$(readlink "$fd")" = "$base/$1" ] || exit 46
    [ "$(stat -Lc %h "$fd")" = 1 ] || exit 46
    size=$(stat -Lc %s "$fd") || exit 44
    [ "$size" -gt 0 ] && [ "$size" -le 16777216 ] || exit 43
}

signature() {
    sum=$(sha256sum < "$fd") || exit 44
    mode=$(stat -Lc %a "$fd") || exit 44
    printf '%s:%s' "${sum%% *}" "$mode"
}

read_image() {
    open_image "$1"
    cat <&3 || exit 44
}

fingerprint() {
    open_image "$1"
    signature
}

install_image() {
    open_image "$1"
    expected=$2
    next=$3
    newmode=${next##*:}
    [ "$(signature)" = "$expected" ] || exit 45
    identity=$(stat -Lc "%d:%i" "$fd") || exit 44
    owner=$(stat -Lc '%u:%g' "$fd") || exit 44
    context=$(ls -ZdL "$fd") || exit 47
    context=${context%% *}
    # Private staging next to the target keeps the final rename on the same mount.
    stage=$(mktemp -d ./.mipaycard-XXXXXXXX) || exit 47
    exec 4<"$stage" || exit 47
    work="$fds/4"
    [ "$(readlink "$work")" = "$base/${stage#./}" ] || exit 46
    trap 'rm -f "$work/data"; rmdir "$stage"' EXIT
    trap 'exit 47' HUP INT TERM
    cat > "$work/data" || exit 47
    sum=$(sha256sum < "$work/data") || exit 47
    [ "${sum%% *}" = "${next%:*}" ] || exit 47
    if [ "$(stat -c '%u:%g' "$work/data")" != "$owner" ]; then
        chown "$owner" "$work/data" || exit 47
    fi
    label=$(ls -Zd "$work/data") || exit 47
    if [ "${label%% *}" != "$context" ]; then
        chcon "$context" "$work/data" || exit 47
    fi
    chmod "$newmode" "$work/data" || exit 47
    label=$(ls -Zd "$work/data") || exit 47
    [ "${label%% *}" = "$context" ] && [ "$(stat -c '%u:%g:%a' "$work/data")" = "$owner:$newmode" ] || exit 47
    # Recheck the live name and bytes after staging. A cache refresh cancels this edit.
    open_image "$1"
    [ "$(signature)" = "$expected" ] || exit 45
    [ "$(stat -Lc '%d:%i' "$fd")" = "$identity" ] || exit 45
    mv -fT "$work/data" "$file" || exit 47
    open_image "$1"
    [ "$(signature)" = "$next" ] || exit 48
}

evict_image() {
    open_image "$1"
    [ "$(signature)" = "$2" ] || exit 45
    rm -f "$file" || exit 47
    [ ! -e "$file" ] || exit 48
}
