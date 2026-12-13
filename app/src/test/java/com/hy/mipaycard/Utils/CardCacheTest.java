package com.hy.mipaycard.Utils;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

/** Run the APK's exact shell resource as a normal Linux user, through a controlled su -c fixture. */
public class CardCacheTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private File su, target, state, preview, root;
    private cmdUtil shell;
    private CacheAccess access;
    private CardCache store;
    private byte[] original, replacement;
    private static final String WEIRD = "-空 格'\n$中[1];(图).0";

    @Before public void setUp() throws Exception {
        root = tmp.newFolder("device");
        target = new File(root, "images");
        assertTrue(target.mkdir());
        state = tmp.newFolder("private-files");
        preview = tmp.newFolder("private-cache");
        su = tmp.newFile("su");
        stub("echo 0", "");
        shell = session(4000);
        access = new CacheAccess(shell, root.getPath(), "images");
        store = new CardCache(access, CardCacheTest::isImage, state, preview);
        original = png(0x0077aa);
        replacement = png(0xdd5533);
    }
    private cmdUtil session(long timeout) {
        return new cmdUtil(Collections.singletonList(su.getAbsolutePath()), timeout);
    }
    private void stub(String id, String beforeCommand) throws IOException {
        String script = "#!/bin/sh\n[ \"$1\" = '-c' ] && [ \"$#\" = 2 ] || exit 91\n"
                + "if [ \"$2\" = 'id -u' ]; then " + id + "; exit $?; fi\n"
                + beforeCommand + "\nexec /bin/sh -c \"$2\"\n";
        Files.write(su.toPath(), script.getBytes(StandardCharsets.UTF_8));
        assertTrue(su.setExecutable(true));
    }
    private static byte[] png(int color) throws IOException {
        try (InputStream in = CardCacheTest.class.getResourceAsStream("/images/" + color + ".png")) {
            return CardCache.readBounded(in);
        }
    }
    private static boolean isImage(byte[] data) {
        // AGP compiles against Android stubs; the host JDK supplies ImageIO at test time.
        try {
            return Class.forName("javax.imageio.ImageIO").getMethod("read", InputStream.class)
                    .invoke(null, new ByteArrayInputStream(data)) != null;
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
    private File add(String name, byte[] bytes) throws IOException {
        File file = new File(target, name);
        Files.write(file.toPath(), bytes);
        return file;
    }
    private void check(String name, byte[] expected) throws IOException {
        assertArrayEquals(expected, Files.readAllBytes(new File(target, name).toPath()));
    }

    @Test public void authorizedNonInteractiveSuChecksActualUid() throws Exception {
        assertEquals(su.getAbsolutePath(), shell.authorize());
        stub("echo 10042", "");
        cmdUtil.Failure f = assertThrows(cmdUtil.Failure.class, shell::authorize);
        assertTrue(f.getMessage().contains("未授权"));
        assertEquals(Integer.valueOf(0), f.exitCode);
    }
    @Test public void deniedUnavailableAndUnexpectedSuAreDistinct() throws Exception {
        stub("echo refused >&2; exit 1", "");
        assertEquals(Integer.valueOf(1), assertThrows(cmdUtil.Failure.class, shell::authorize).exitCode);
        stub("exit 63", "");
        assertTrue(assertThrows(cmdUtil.Failure.class, shell::authorize).getMessage().contains("异常"));
        assertTrue(su.delete());
        assertTrue(assertThrows(cmdUtil.Failure.class, shell::authorize).getMessage().contains("不可用"));
    }
    @Test public void pipesDrainConcurrentlyAndStatusIsSeparate() throws Exception {
        cmdUtil.Result r = shell.run("head -c 250000 /dev/zero >&2; head -c 180000 /dev/zero; exit 17", null, 200000);
        assertEquals(17, r.exitCode);
        assertEquals(180000, r.stdout.length);
        assertEquals(8192, r.stderr.length());
        byte[] binary = {0, 10, -1, 27};
        assertArrayEquals(binary, shell.run("cat", binary, 9).stdout);
    }
    @Test public void timeoutReturnsAndNextCommandWorks() throws Exception {
        cmdUtil shortShell = session(300);
        long start = System.nanoTime();
        assertTrue(assertThrows(cmdUtil.Failure.class, () -> shortShell.run("exec sleep 5", null, 16))
                .getMessage().contains("超时"));
        assertTrue(System.nanoTime() - start < 3000000000L);
        assertEquals("ready", shortShell.run("printf ready", null, 16).text());
    }
    @Test public void directoryMissingAndDeniedAreDistinct() throws Exception {
        CacheAccess missing = new CacheAccess(shell, root.getPath(), "absent");
        assertEquals(Integer.valueOf(41), assertThrows(cmdUtil.Failure.class, missing::list).exitCode);
        Files.setPosixFilePermissions(target.toPath(), PosixFilePermissions.fromString("---------"));
        try {
            // Scenarios also run on root-owned CI workers with an explicit simulated denial.
            if (target.canRead()) stub("echo 0", "exit 40");
            assertEquals(Integer.valueOf(40), assertThrows(cmdUtil.Failure.class, access::list).exitCode);
        } finally { target.setReadable(true, true); target.setExecutable(true, true); }
    }
    @Test public void directoryWithoutValidImages() throws Exception {
        add("journal", original);
        add("empty.0", new byte[0]);
        add("bad.0", "not an image".getBytes(StandardCharsets.UTF_8));
        try (CardCache.Scan scan = store.scan()) {
            assertEquals(2, scan.candidates);
            assertEquals(2, scan.invalid);
            assertTrue(scan.images.isEmpty());
        }
    }
    @Test public void fiftyImagesWithSpecialNamesAndStderrNoise() throws Exception {
        for (int i = 0; i < 49; i++) add("key" + i + ".0", original);
        add(WEIRD, original);
        add("journal", original);
        Files.createSymbolicLink(new File(target, "link.0").toPath(), su.toPath());
        stub("echo 0", "echo 'diagnostic.0' >&2");
        try (CardCache.Scan scan = store.scan()) {
            assertEquals(50, scan.images.size());
            assertEquals(50, scan.copied);
            assertTrue(new File(scan.directory, WEIRD).isFile());
            assertEquals("rw-------", PosixFilePermissions.toString(
                    Files.getPosixFilePermissions(new File(scan.directory, WEIRD).toPath())));
            assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(scan.directory.toPath())));
            assertFalse(new File(scan.directory, "diagnostic.0").exists());
        }
        assertEquals(0, preview.list().length);
        assertFalse(CacheAccess.validName("../escape.0"));
    }
    @Test public void copyErrorNotReportedAsEmptyOrSuccess() throws Exception {
        add("ok.0", original);
        add("broken.0", original);
        stub("echo 0", "case \"$2\" in *\"read_image 'broken.0'\") exit 44;; esac");
        try (CardCache.Scan scan = store.scan()) {
            assertEquals(1, scan.failed);
            assertEquals(1, scan.images.size());
            assertEquals(Integer.valueOf(44), CardCache.code(scan.lastFailure));
        }
    }
    @Test public void backupRepeatedReplacementAndRestoreExactBytesAndMode() throws Exception {
        File file = add(WEIRD, original);
        Files.setPosixFilePermissions(file.toPath(), PosixFilePermissions.fromString("rw-r-----"));
        String initial = access.fingerprint(WEIRD);
        List<String> group = Collections.singletonList(WEIRD);
        store.replace(group, replacement, true);
        check(WEIRD, replacement);
        assertTrue(access.fingerprint(WEIRD).endsWith(":440"));
        store.replace(group, png(0xff2211), false);
        store.restore(group);
        check(WEIRD, original);
        assertEquals(initial, access.fingerprint(WEIRD));
        assertEquals(1, target.list().length);
    }
    @Test public void associatedWriteFailureRollsBackEarlierMember() throws Exception {
        add("a.0", original); add("b.0", original);
        stub("echo 0", "case \"$2\" in *\"install_image 'b.0'\"*) exit 47;; esac");
        cmdUtil.Failure failure = assertThrows(cmdUtil.Failure.class,
                () -> store.replace(Arrays.asList("a.0", "b.0"), replacement, false));
        assertEquals(Integer.valueOf(47), failure.exitCode);
        assertTrue(failure.getMessage().contains("已核对并回退"));
        check("a.0", original); check("b.0", original);
        assertFalse(new File(state, "pending").exists());
    }
    @Test public void interruptedJournalRecoversNextSession() throws Exception {
        add("a.0", original); add("b.0", original);
        File interrupted = new File(root, "interrupted");
        stub("echo 0", "case \"$2\" in *\"install_image 'b.0'\"*) touch "
                + cmdUtil.quote(interrupted.toString()) + "; exit 47;; esac\n"
                + "if [ -f " + cmdUtil.quote(interrupted.toString()) + " ]; then exit 65; fi");
        assertThrows(IOException.class, () -> store.replace(Arrays.asList("a.0", "b.0"), replacement, false));
        assertTrue(new File(state, "pending").isDirectory()); check("a.0", replacement);
        stub("echo 0", "");
        new CardCache(new CacheAccess(session(4000), root.toString(), "images"), CardCacheTest::isImage,
                state, preview).recover();
        check("a.0", original); check("b.0", original);
        assertFalse(new File(state, "pending").exists());
    }
    @Test public void externalRefreshDuringGroupPreservedAndDoesNotBlockNextScan() throws Exception {
        add("a.0", original); add("b.0", original);
        byte[] independent = png(0xff2211);
        File outside = tmp.newFile("wallet-refresh");
        Files.write(outside.toPath(), independent);
        stub("echo 0", "case \"$2\" in *\"install_image 'b.0'\"*) cp "
                + cmdUtil.quote(outside.getPath()) + " " + cmdUtil.quote(new File(target, "b.0").getPath()) + "; exit 45;; esac");
        assertThrows(IOException.class, () -> store.replace(Arrays.asList("a.0", "b.0"), replacement, false));
        check("a.0", original);
        check("b.0", independent);
        assertTrue(new File(state, "last-conflict").isDirectory());
        try (CardCache.Scan scan = store.scan()) { assertEquals(2, scan.images.size()); }
    }

    @Test public void linkedFilesAndLinkedDirectoriesAreRefused() throws Exception {
        File outside = tmp.newFile("unrelated");
        Files.write(outside.toPath(), original);
        Files.createSymbolicLink(new File(target, "sym.0").toPath(), outside.toPath());
        Files.createLink(new File(target, "hard.0").toPath(), outside.toPath());
        assertThrows(cmdUtil.Failure.class, () -> access.read("sym.0"));
        assertThrows(cmdUtil.Failure.class, () -> access.read("hard.0"));
        Files.createSymbolicLink(new File(root, "alias").toPath(), target.toPath());
        assertThrows(cmdUtil.Failure.class, () -> new CacheAccess(shell, root.toString(), "alias").list());
        assertArrayEquals(original, Files.readAllBytes(outside.toPath()));
    }
    @Test public void corruptOriginalBlocksRestoreAndKeepsLiveImage() throws Exception {
        add("a.0", original);
        store.replace(Collections.singletonList("a.0"), replacement, false);
        File[] saved = new File(state, "originals").listFiles();
        assertEquals(1, saved.length);
        Files.write(new File(saved[0], "image").toPath(), new byte[]{1, 2});
        assertThrows(IOException.class, () -> store.restore(Collections.singletonList("a.0")));
        check("a.0", replacement);
    }
    @Test public void copyToUnusablePrivateCacheFailsVisibly() throws Exception {
        add("ok.0", original);
        CardCache bad = new CardCache(access, CardCacheTest::isImage, state, tmp.newFile("not-a-directory"));
        assertThrows(IOException.class, bad::scan);
        check("ok.0", original);
    }
    @Test public void refuseChangedLiveFileAndOnlyEvictConfirmedImage() throws Exception {
        add("a.0", original); add("journal", original);
        String old = access.fingerprint("a.0");
        add("a.0", replacement);
        assertEquals(Integer.valueOf(45), assertThrows(cmdUtil.Failure.class,
                () -> access.install("a.0", old, old, original)).exitCode);
        check("a.0", replacement);
        add("bad.0", new byte[]{0,1,2});
        assertThrows(IOException.class, () -> store.evictLegacy("bad.0"));
        store.evictLegacy("a.0");
        assertFalse(new File(target, "a.0").exists());
        check("journal", original);
    }
}
