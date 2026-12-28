// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright © 2026 ernestomicco2026-cell e gli autori dei contributi
package com.mg4.voice.audio;

import android.content.Context;
import android.content.res.AssetManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Copia una cartella degli assets nella memoria interna dell'app (filesDir), una volta sola.
 * Serve perche' Vosk e espeak-ng vogliono un percorso vero sul file system, non un asset.
 * Un file marcatore con il versionCode evita di ricopiare tutto a ogni avvio.
 */
public final class AssetFiles {

    private AssetFiles() {}

    /** true se negli assets esiste la cartella (o il file) indicata. */
    public static boolean exists(Context c, String assetPath) {
        try {
            AssetManager am = c.getAssets();
            String[] list = am.list(assetPath);
            if (list != null && list.length > 0) return true;
            InputStream in = am.open(assetPath);
            in.close();
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Copia assets/assetDir in filesDir/assetDir (se non gia' fatto per questa versione). */
    public static File sync(Context c, String assetDir) throws IOException {
        File dst = new File(c.getFilesDir(), assetDir);
        File marker = new File(dst, ".copied-" + versionCode(c));
        if (marker.exists()) return dst;
        deleteRecursive(dst);
        copyDir(c.getAssets(), assetDir, dst);
        if (!marker.createNewFile() && !marker.exists()) throw new IOException("marker");
        return dst;
    }

    private static void copyDir(AssetManager am, String path, File dst) throws IOException {
        String[] children = am.list(path);
        if (children == null || children.length == 0) {
            copyFile(am, path, dst);
            return;
        }
        if (!dst.isDirectory() && !dst.mkdirs()) throw new IOException("mkdir " + dst);
        for (String ch : children) copyDir(am, path + "/" + ch, new File(dst, ch));
    }

    private static void copyFile(AssetManager am, String path, File dst) throws IOException {
        File parent = dst.getParentFile();
        if (parent != null && !parent.isDirectory()) parent.mkdirs();
        byte[] buf = new byte[64 * 1024];
        try (InputStream in = am.open(path); OutputStream out = new FileOutputStream(dst)) {
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursive(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    @SuppressWarnings("deprecation")
    private static long versionCode(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 0;
        }
    }
}
