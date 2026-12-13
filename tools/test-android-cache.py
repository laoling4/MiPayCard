#!/usr/bin/env python3
"""Exercise the production cache.sh using disposable images and the device's own shell/Toybox."""
import hashlib
from pathlib import Path
import re
import shlex
import subprocess
import sys

if len(sys.argv) != 2:
    sys.exit("Usage: python3 tools/test-android-cache.py ADB_SERIAL")
adb = ["adb", "-s", sys.argv[1]]
project = Path(__file__).resolve().parents[1]
quote = shlex.quote


def shell(command, data=b"", expected=0):
    proc = subprocess.run(adb + ["shell", "-T", command], input=data, capture_output=True, timeout=35)
    if proc.returncode != expected:
        raise RuntimeError(f"Expected exit {expected}, got {proc.returncode}: "
                           f"{proc.stderr.decode(errors='replace')}")
    return proc.stdout


def digest(data):
    return hashlib.sha256(data).hexdigest()


work = shell("mktemp -d /data/local/tmp/mipaycard-test.XXXXXXXX").decode().strip()
if not re.fullmatch(r"/data/local/tmp/mipaycard-test\.[a-zA-Z0-9]+", work):
    sys.exit("Invalid temporary directory")
name = "-空 格'\n[卡].0"
original = (project / "app/src/test/resources/images/30634.png").read_bytes()
replacement = (project / "app/src/test/resources/images/14505267.png").read_bytes()
try:
    print(shell("getprop ro.build.version.release; getprop ro.build.version.sdk; getenforce; id -u").decode().strip())
    script = (project / "app/src/main/resources/com/hy/mipaycard/Utils/cache.sh").read_bytes()
    shell(f"cat > {quote(work + '/cache.sh')} && mkdir {quote(work + '/images')}", script)
    prefix = f". {quote(work + '/cache.sh')}\nenter {quote(work)} images\n"
    create = f"cd {quote(work + '/images')} && "
    shell(create + f"cat > {quote(name)} && chmod 640 ./{quote(name)}", original)
    shell(create + "cat > 'two.0'", replacement)
    shell(create + "touch 'empty.0' journal; ln -s journal link.0")
    records = shell(prefix + "entries").split(b"\0")
    assert sorted(records) == sorted([b"", b"./empty.0", b"./two.0", ("./" + name).encode()])
    assert shell(prefix + "read_image " + quote(name)) == original
    shell(prefix + "read_image empty.0", expected=43)
    shell(prefix + "read_image link.0", expected=46)
    shell(f". {quote(work + '/cache.sh')}\nenter {quote(work)} missing", expected=41)
    before = digest(original) + ":640"
    after = digest(replacement) + ":640"
    target = quote(name)
    metadata = create + f"stat -c '%u:%g:%a' ./{target}; ls -Zd ./{target}"
    saved = shell(metadata)
    assert shell(prefix + "fingerprint " + target).decode() == before
    shell(prefix + f"install_image {target} {before} {after}", replacement)
    assert shell(prefix + "read_image " + target) == replacement
    assert shell(metadata) == saved
    shell(prefix + f"install_image {target} {before} {after}", replacement, expected=45)
    shell(prefix + f"install_image {target} {after} {before}", b"broken pipe", expected=47)
    assert shell(prefix + "read_image " + target) == replacement
    shell(prefix + f"install_image {target} {after} {before}", original)
    assert shell(prefix + "read_image " + target) == original
    assert shell(metadata) == saved
    assert not shell(create + "find . -name '.mipaycard-*' -print")
    print("PASS: NUL listing, byte stream, file types, hashes, write, failed write, restore, UID/GID/mode/SELinux context and staging cleanup")
finally:
    # work is the exact mktemp result, validated above.
    shell("rm -rf " + quote(work))
