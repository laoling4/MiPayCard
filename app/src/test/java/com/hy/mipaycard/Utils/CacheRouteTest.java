package com.hy.mipaycard.Utils;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

/** Two disposable directory trees model what the same cache path exposes to each SU mode. */
public class CacheRouteTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private static final String CACHE = CacheAccess.Target.TRANSIT.directory;
    private static final String NAME = "private-fixture-key.0";
    private File normal, master, su, log;
    private CacheAccess access;

    @Before public void setup() throws Exception {
        normal = tmp.newFolder("default");
        master = tmp.newFolder("master");
        log = tmp.newFile("calls");
        su = tmp.newFile("su");
        for (File base : Arrays.asList(normal, master)) {
            assertTrue(new File(base, "ce").mkdir());
            assertTrue(new File(base, "legacy").mkdir());
        }
        configure("echo 0", "echo 0", "");
        cmdUtil shell = new cmdUtil(Collections.singletonList(su.getPath()), 5000);
        // The fixture selects a root by cwd. Production uses only validated absolute anchors.
        access = new CacheAccess(shell, Arrays.asList(new CacheLocation("ce", CACHE),
                new CacheLocation("legacy", CACHE)), true);
    }

    private void configure(String defaultId, String masterId, String beforeCommand) throws Exception {
        String script = "#!/bin/sh\nmode=default\nbase=" + cmdUtil.quote(normal.getPath()) + "\n"
                + "if [ \"$1\" = -M ]; then mode=master; base=" + cmdUtil.quote(master.getPath()) + "; shift; fi\n"
                + "[ \"$1\" = -c ] && [ \"$#\" = 2 ] || exit 91\n"
                + "if [ \"$2\" = 'id -u' ]; then\n echo \"$mode:id\" >> " + cmdUtil.quote(log.getPath()) + "\n"
                + " if [ \"$mode\" = master ]; then " + masterId + "; else " + defaultId + "; fi\n exit $?\nfi\n"
                + "echo \"$mode:command\" >> " + cmdUtil.quote(log.getPath()) + "\ncd \"$base\" || exit 92\n"
                + beforeCommand + "\nexec /bin/sh -c \"$2\"\n";
        Files.write(su.toPath(), script.getBytes(StandardCharsets.UTF_8));
        assertTrue(su.setExecutable(true));
    }

    private String calls() throws Exception {
        return new String(Files.readAllBytes(log.toPath()), StandardCharsets.UTF_8);
    }
    private File images(File view, String alias) throws Exception {
        return Files.createDirectories(new File(new File(view, alias), CACHE).toPath()).toFile();
    }
    private static byte[] sample(String id) throws Exception {
        try (InputStream bytes = CacheRouteTest.class.getResourceAsStream("/images/" + id + ".png")) {
            return CardCache.readBounded(bytes);
        }
    }
    private cmdUtil.Failure failure() { return assertThrows(cmdUtil.Failure.class, access::list); }

    @Test public void missingFromDefaultViewReadsReplacesAndRestoresInMasterView() throws Exception {
        File directory = images(master, "ce");
        File file = new File(directory, NAME);
        byte[] original = sample("30634");
        byte[] next = sample("14505267");
        Files.write(file.toPath(), original);
        CardCache storage = new CardCache(access, data -> Arrays.equals(original, data) || Arrays.equals(next, data),
                tmp.newFolder("files"), tmp.newFolder("previews"));
        try (CardCache.Scan scan = storage.inspect()) {
            assertEquals(1, scan.images.size());
            assertArrayEquals(original, Files.readAllBytes(scan.images.get(0).toPath()));
        }
        assertTrue(access.report().contains("退出码 41"));
        assertTrue(access.report().contains("su -M -c 'id -u' → 0（退出码 0）"));
        assertTrue(access.report().contains("su -M · ce/" + CACHE));
        assertTrue(access.report().contains("已选用"));
        assertFalse(access.report().contains(NAME));
        storage.replace(Collections.singletonList(NAME), next, false);
        assertArrayEquals(next, Files.readAllBytes(file.toPath()));
        storage.restore(Collections.singletonList(NAME));
        assertArrayEquals(original, Files.readAllBytes(file.toPath()));
        assertTrue(calls().startsWith("default:id\ndefault:command\ndefault:command\nmaster:id\nmaster:command\n"));
        assertFalse(calls().substring(calls().indexOf("master:id")).contains("default:"));
    }

    @Test public void ordinaryAliasWorksWithoutRequestingMasterEvenIfCacheIsEmpty() throws Exception {
        images(normal, "legacy");
        assertTrue(access.list().isEmpty());
        assertTrue(access.report().contains("默认 SU · legacy/" + CACHE));
        assertFalse(calls().contains("master:"));
    }

    @Test public void unsupportedMasterPreservesOrdinaryPathFailureAndItsOwnStatus() throws Exception {
        configure("echo 0", "echo 'unknown option -M' >&2; exit 2", "");
        cmdUtil.Failure e = failure();
        assertEquals(Integer.valueOf(2), e.exitCode);
        assertTrue(e.getMessage().contains("41"));
        assertTrue(e.getMessage().contains("不支持 -M"));
        assertTrue(access.report().contains("退出码 2"));
        assertFalse(calls().contains("master:command"));
    }

    @Test public void alternateModeMustVerifyUidZeroBeforeProbingItsPaths() throws Exception {
        configure("echo 0", "echo 10042", "");
        images(master, "ce");
        assertTrue(failure().getMessage().contains("su -M 未验证到 UID 0"));
        assertFalse(calls().contains("master:command"));
    }

    @Test public void deniedOrdinaryAuthorizationDoesNotTryAlternateSuMode() throws Exception {
        configure("echo denied >&2; exit 1", "echo 0", "");
        assertTrue(failure().getMessage().contains("未授权"));
        assertEquals("default:id\n", calls());
    }

    @Test public void bothViewsMissingReportDeepestConfirmedComponent() throws Exception {
        assertTrue(new File(master, "ce/com.miui.tsmclient/cache").mkdirs());
        cmdUtil.Failure e = failure();
        assertEquals(Integer.valueOf(41), e.exitCode);
        assertTrue(e.getMessage().endsWith("ce/" + CACHE));
        assertTrue(access.report().contains("找不到路径：ce/com.miui.tsmclient（退出码 41）"));
        assertTrue(access.report().contains("找不到路径：ce/" + CACHE + "（退出码 41）"));
        assertTrue(access.report().contains("su -M"));
    }

    @Test public void replacementCacheInSamePathIsRejectedWithoutRedirectingEdits() throws Exception {
        File directory = images(normal, "ce");
        byte[] original = sample("30634");
        Files.write(new File(directory, NAME).toPath(), original);
        String before = access.fingerprint(NAME);
        assertTrue(directory.renameTo(new File(directory.getParentFile(), "retired")));
        assertTrue(directory.mkdir());
        byte[] independent = sample("14505267");
        File live = new File(directory, NAME);
        Files.write(live.toPath(), independent);
        images(master, "ce");
        cmdUtil.Failure e = assertThrows(cmdUtil.Failure.class, () -> access.install(NAME, before, before, original));
        assertEquals(Integer.valueOf(46), e.exitCode);
        assertArrayEquals(independent, Files.readAllBytes(live.toPath()));
        assertFalse(calls().contains("master:"));
    }

    @Test public void linkedPackageComponentStopsSelectionBeforeOtherViews() throws Exception {
        Files.createSymbolicLink(new File(normal, "ce/com.miui.tsmclient").toPath(), tmp.newFolder().toPath());
        images(master, "ce");
        assertEquals(Integer.valueOf(46), failure().exitCode);
        assertFalse(calls().contains("master:"));
    }

    private void statError(String error) throws Exception {
        File bin = tmp.newFolder();
        File stat = new File(bin, "stat");
        Files.write(stat.toPath(), ("#!/bin/sh\necho " + cmdUtil.quote(error) + " >&2\nexit 1\n").getBytes(StandardCharsets.UTF_8));
        assertTrue(stat.setExecutable(true));
        configure("echo 0", "echo 0", "export PATH=" + cmdUtil.quote(bin.getPath()) + ":\"$PATH\"");
    }

    @Test public void permissionErrnoWhenLookingUpComponentIsNotReportedAsMissing() throws Exception {
        statError("stat: Permission denied");
        assertEquals(Integer.valueOf(42), failure().exitCode);
        assertFalse(access.report().contains("退出码 41"));
    }

    @Test public void unexpectedStatFailureRemainsIndeterminateAndSanitized() throws Exception {
        statError("stat: unexpected private-fixture-key.0");
        assertEquals(Integer.valueOf(49), failure().exitCode);
        assertFalse(access.report().contains(NAME));
        assertFalse(calls().contains("master:"));
    }

    @Test public void candidatePathsStayInCurrentUserAndAuthorizedVolume() {
        CacheAccess.Target t = CacheAccess.Target.TRANSIT;
        List<CacheLocation> owner = CacheLocation.candidates(t, 0, "/data/data/" + t.pkg);
        assertEquals(2, owner.size());
        assertEquals("/data/data/" + CACHE, owner.get(0).path());
        assertEquals("/data/user/0/" + CACHE, owner.get(1).path());
        for (String other : Arrays.asList("/data/data/" + t.pkg, "/data/user/0/" + t.pkg,
                "/data/user/999/../0/" + t.pkg, "/data/user_de/999/" + t.pkg, "/data/local/tmp/" + t.pkg)) {
            List<CacheLocation> profile = CacheLocation.candidates(t, 999, other);
            assertEquals(1, profile.size());
            assertEquals("/data/user/999/" + CACHE, profile.get(0).path());
        }
        String volume = "/mnt/expand/01234567-89ab-cdef-0123-456789abcdef/user/10";
        List<CacheLocation> adopted = CacheLocation.candidates(t, 10, volume + "/" + t.pkg);
        assertEquals(1, adopted.size());
        assertEquals(volume + "/" + CACHE, adopted.get(0).path());
    }
}
