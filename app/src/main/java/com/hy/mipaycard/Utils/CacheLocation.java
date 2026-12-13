package com.hy.mipaycard.Utils;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Process;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

/** Candidate spellings of one target's image cache, all in the caller's Android user. */
final class CacheLocation {
    final String anchor, relative;

    CacheLocation(String anchor, String relative) {
        this.anchor = anchor;
        this.relative = relative;
    }

    String path() { return anchor + "/" + relative; }

    String component(int step) {
        String[] parts = relative.split("/");
        if (step < 0 || step > parts.length) return path();
        StringBuilder prefix = new StringBuilder(anchor);
        for (int i = 0; i < step; i++) prefix.append('/').append(parts[i]);
        return prefix.toString();
    }

    static int currentUser() {
        // Android's multi-user UID layout (UserHandle.PER_USER_RANGE, hidden in the public SDK).
        return Process.myUid() / 100000;
    }

    static List<CacheLocation> forTarget(Context c, CacheAccess.Target target) {
        String dataDir = null;
        if (target != CacheAccess.Target.ONEPLUS) {
            try {
                dataDir = c.getPackageManager().getApplicationInfo(target.pkg, 0).dataDir;
            } catch (PackageManager.NameNotFoundException | SecurityException ignored) {
                // Package visibility can be restricted. Only try this user's known CE aliases.
            }
        }
        return candidates(target, currentUser(), dataDir);
    }

    static List<CacheLocation> candidates(CacheAccess.Target target, int user, String dataDir) {
        if (target == CacheAccess.Target.ONEPLUS)
            return Collections.singletonList(new CacheLocation(target.anchor, target.directory));
        String perUser = "/data/user/" + user;
        LinkedHashSet<String> anchors = new LinkedHashSet<>();
        String suffix = "/" + target.pkg;
        if (dataDir != null && dataDir.endsWith(suffix)) {
            String parent = dataDir.substring(0, dataDir.length() - suffix.length());
            // A moved installation has a single PackageManager-selected CE volume.
            if (parent.matches("/mnt/expand/[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}/user/" + user))
                return Collections.singletonList(new CacheLocation(parent, target.directory));
            if (parent.equals(perUser) || (user == 0 && parent.equals(target.anchor))) anchors.add(parent);
        }
        anchors.add(perUser);
        if (user == 0) anchors.add(target.anchor);
        List<CacheLocation> result = new ArrayList<>();
        for (String anchor : anchors) result.add(new CacheLocation(anchor, target.directory));
        return result;
    }
}
