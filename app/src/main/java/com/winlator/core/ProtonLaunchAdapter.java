package com.winlator.core;

import com.winlator.xenvironment.RootFS;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Prepares an imported x86_64 Proton runtime for Winlator's Box64 launcher.
 *
 * WCP prefix creation is handled by ProtonPackageInstaller. This adapter
 * validates that prefix and points Wine/Box64 at the matching Proton payload.
 */
public final class ProtonLaunchAdapter {
    private ProtonLaunchAdapter() {}

    public static boolean isContainerPrefixValid(RootFS rootFS) {
        if (rootFS == null || !rootFS.isProtonRuntime()) return false;

        File rootDir = rootFS.getRootDir();
        File runtimeRoot = new File(rootDir.getPath() + rootFS.getWinePath());
        File prefix = new File(rootDir.getPath() + RootFS.WINEPREFIX);
        File wine = new File(new File(runtimeRoot, "bin"), "wine");
        File wine64 = new File(new File(runtimeRoot, "bin"), "wine64");

        return ProtonPackageInstaller.isValidInstalledRuntime(runtimeRoot) &&
                (wine.isFile() && wine.canExecute() || wine64.isFile() && wine64.canExecute()) &&
                new File(prefix, "system.reg").isFile() &&
                new File(prefix, "user.reg").isFile() &&
                new File(prefix, "drive_c/windows/system32").isDirectory() &&
                new File(prefix, "drive_c/windows/syswow64").isDirectory();
    }

    /**
     * Adds runtime-specific paths and prefix variables after user overrides
     * have been merged, so a container cannot accidentally launch another
     * Wine installation while marked as Proton.
     */
    public static boolean configure(RootFS rootFS, EnvVars envVars) {
        if (!isContainerPrefixValid(rootFS) || envVars == null) return false;

        File rootDir = rootFS.getRootDir();
        // RootFS paths are guest-absolute paths. Strip the leading slash before
        // resolving them against the host root directory.
        File runtimeRoot = resolveRootPath(rootDir, rootFS.getWinePath());
        File binDir = new File(runtimeRoot, "bin");
        File libDir = new File(runtimeRoot, "lib");
        File prefix = resolveRootPath(rootDir, RootFS.WINEPREFIX);
        File wine = new File(binDir, "wine");
        if (!wine.isFile()) wine = new File(binDir, "wine64");

        File wineserver = new File(binDir, "wineserver");
        List<String> dllPaths = new ArrayList<>();
        addDirectory(dllPaths, new File(libDir, "wine/x86_64-unix"));
        addDirectory(dllPaths, new File(libDir, "wine/i386-unix"));
        addDirectory(dllPaths, new File(libDir, "wine/x86_64-windows"));
        addDirectory(dllPaths, new File(libDir, "wine/i386-windows"));

        envVars.put("PATH", prependPath(binDir.getAbsolutePath(), envVars.get("PATH")));
        envVars.put("WINEPREFIX", prefix.getAbsolutePath());
        envVars.put("WINELOADER", wine.getAbsolutePath());
        if (wineserver.isFile() && wineserver.canExecute()) {
            envVars.put("WINESERVER", wineserver.getAbsolutePath());
        }
        if (!dllPaths.isEmpty()) {
            envVars.put("WINEDLLPATH", joinPaths(dllPaths));
        }

        envVars.put("PROTONPATH", runtimeRoot.getAbsolutePath());
        envVars.put("SteamAppId", "0");
        envVars.put("SteamGameId", "0");

        String libraryPath = envVars.get("LD_LIBRARY_PATH");
        envVars.put("LD_LIBRARY_PATH", prependPath(libDir.getAbsolutePath(), libraryPath));
        String box64LibraryPath = envVars.get("BOX64_LD_LIBRARY_PATH");
        envVars.put("BOX64_LD_LIBRARY_PATH", prependPath(libDir.getAbsolutePath(), box64LibraryPath));
        return true;
    }

    private static File resolveRootPath(File rootDir, String guestAbsolutePath) {
        String relativePath = guestAbsolutePath.startsWith("/")
                ? guestAbsolutePath.substring(1) : guestAbsolutePath;
        return new File(rootDir, relativePath);
    }

    private static String joinPaths(List<String> paths) {
        StringBuilder result = new StringBuilder();
        for (String path : paths) {
            if (result.length() > 0) result.append(File.pathSeparator);
            result.append(path);
        }
        return result.toString();
    }

    private static void addDirectory(List<String> paths, File directory) {
        if (directory.isDirectory()) paths.add(directory.getAbsolutePath());
    }

    private static String prependPath(String first, String remaining) {
        if (remaining == null || remaining.isEmpty()) return first;
        if (remaining.equals(first)) return first;
        return first + File.pathSeparator + remaining;
    }
}
