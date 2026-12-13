# Invoked with fixed operations and shell-quoted arguments by CacheAccess.
# Keep stdout exclusively for records or image bytes.
export LC_ALL=C
umask 077
# Android mksh marks its extra file descriptors close-on-exec. Address the shell that owns them.
fds=/proc/$$/fd

mount_view() {
    current=$(readlink "/proc/$$/ns/mnt" 2>/dev/null)
    system=$(readlink /proc/1/ns/mnt 2>/dev/null)
    if [ -z "$current" ] || [ -z "$system" ]; then view=unknown
    elif [ "$current" = "$system" ]; then view=same
    else view=different
    fi
    printf 'MIPAY_VIEW=%s\n' "$view" >&2
}

path_fail() {
    printf 'MIPAY_STEP=%s\n' "$step" >&2
    exit "$1"
}

# test -e also fails on EACCES. After a failed cd, use stat's C-locale errno
# message to distinguish an absent component from a blocked or indeterminate one.
failed_cd() {
    if detail=$(stat -Lc %i "$1" 2>&1); then
        [ -d "$1" ] || path_fail 46
        path_fail "$2"
    fi
    case "$detail" in
        *"No such file or directory"*) path_fail 41 ;;
        *"Permission denied"*|*"Operation not permitted"*) path_fail 42 ;;
        *"Not a directory"*) path_fail 46 ;;
        *) path_fail 49 ;;
    esac
}

enter() {
    step=0
    cd -P "$1" 2>/dev/null || failed_cd "$1" 42
    base=$(pwd -P) || path_fail 49
    rel=$2
    while [ -n "$rel" ]; do
        step=$((step + 1))
        part=${rel%%/*}
        [ ! -L "./$part" ] || path_fail 46
        if ! cd -P "./$part" 2>/dev/null; then
            if [ "$rel" = "$part" ]; then failed_cd "./$part" 40; fi
            failed_cd "./$part" 42
        fi
        base="$base/$part"
        [ "$(pwd -P)" = "$base" ] || path_fail 46
        [ "$rel" != "$part" ] || break
        rel=${rel#*/}
    done
    [ -r . ] && [ -x . ] || path_fail 40
}

entries() {
    find . -maxdepth 1 -type f -name '*.0' -print0 || path_fail 40
}

directory_id() {
    stat -Lc '%d:%i' . || path_fail 49
}

probe_directory() {
    entries >/dev/null
    directory_id
}

require_directory() {
    id=$(directory_id) || path_fail 49
    [ "$id" = "$1" ] || path_fail 46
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
