package com.dextop.browser.adblock

import android.content.Context
import java.io.File

/**
 * Installs open-source subsetted desktop compatibility TrueType fonts into GeckoView's profile
 * `fonts/` directory before Gecko initializes `gfxFT2FontList` (`NS_APP_USER_PROFILE_LOCAL_50_DIR`).
 *
 * This exposes real FreeType/HarfBuzz font metrics for standard desktop font families natively in C++
 * with zero JavaScript prototype hooks.
 */
object DesktopFontInstaller {

    private const val ASSET_DIR = "desktop_fonts"
    private const val MANAGED_PREFIX = "dextop_"
    private const val FONT_EXTENSION = ".ttf"

    /**
     * Synchronizes bundled desktop compatibility fonts into every existing GeckoView profile dir
     * under `filesDir/mozilla` and returns the number of profile directories updated.
     */
    fun syncProfileFonts(context: Context, enabled: Boolean): Int {
        val mozillaDir = File(context.filesDir, "mozilla")
        val profileDirs = findGeckoProfileDirs(mozillaDir)
        if (profileDirs.isEmpty()) return 0

        val assetNames = if (enabled) {
            runCatching {
                context.assets.list(ASSET_DIR)
                    ?.filter { it.startsWith(MANAGED_PREFIX) && it.endsWith(FONT_EXTENSION) }
                    ?.sorted()
                    .orEmpty()
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        for (profileDir in profileDirs) {
            syncSingleProfileDir(
                fontsDir = File(profileDir, "fonts"),
                enabled = enabled,
                assetNames = assetNames,
                openAsset = { name -> context.assets.open("$ASSET_DIR/$name") }
            )
        }
        return profileDirs.size
    }

    internal fun findGeckoProfileDirs(mozillaDir: File): List<File> {
        if (!mozillaDir.isDirectory) return emptyList()

        val found = linkedMapOf<String, File>()
        fun addIfProfile(dir: File) {
            if (!dir.isDirectory) return
            val canonical = runCatching { dir.canonicalFile }.getOrElse { dir }
            found.putIfAbsent(canonical.path, canonical)
        }

        val profilesIni = File(mozillaDir, "profiles.ini")
        if (profilesIni.isFile) {
            parseProfilesIniDirs(mozillaDir, profilesIni.readText()).forEach(::addIfProfile)
        }

        mozillaDir.listFiles()?.forEach { child ->
            if (!child.isDirectory) return@forEach
            val looksLikeProfile = child.name.contains(".default") ||
                File(child, "prefs.js").exists() ||
                File(child, "times.json").exists() ||
                File(child, "fonts").isDirectory
            if (looksLikeProfile) {
                addIfProfile(child)
            }
        }

        return found.values.toList()
    }

    internal fun parseProfilesIniDirs(mozillaDir: File, iniText: String): List<File> {
        val dirs = mutableListOf<File>()
        var currentPath: String? = null
        var currentIsRelative = true

        fun flushSection() {
            val raw = currentPath?.trim().orEmpty()
            if (raw.isNotEmpty()) {
                val candidate = if (currentIsRelative) File(mozillaDir, raw) else File(raw)
                if (candidate.isDirectory) {
                    dirs += candidate
                }
            }
            currentPath = null
            currentIsRelative = true
        }

        for (rawLine in iniText.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith(';') || line.startsWith('#')) continue
            if (line.startsWith('[') && line.endsWith(']')) {
                flushSection()
                continue
            }
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val key = line.substring(0, eq).trim()
            val value = line.substring(eq + 1).trim()
            when {
                key.equals("Path", ignoreCase = true) -> currentPath = value
                key.equals("IsRelative", ignoreCase = true) -> currentIsRelative = value != "0"
            }
        }
        flushSection()
        return dirs
    }

    internal inline fun syncSingleProfileDir(
        fontsDir: File,
        enabled: Boolean,
        assetNames: List<String>,
        openAsset: (String) -> java.io.InputStream
    ) {
        if (!enabled) {
            if (!fontsDir.isDirectory) return
            fontsDir.listFiles()?.forEach { file ->
                if (file.isFile && file.name.startsWith(MANAGED_PREFIX) && file.name.endsWith(FONT_EXTENSION)) {
                    file.delete()
                }
            }
            return
        }

        if (!fontsDir.exists() && !fontsDir.mkdirs()) return
        val expectedSet = assetNames.toHashSet()

        fontsDir.listFiles()?.forEach { existing ->
            if (existing.isFile &&
                existing.name.startsWith(MANAGED_PREFIX) &&
                existing.name.endsWith(FONT_EXTENSION) &&
                existing.name !in expectedSet
            ) {
                existing.delete()
            }
        }

        for (name in assetNames) {
            val bytes = runCatching { openAsset(name).use { it.readBytes() } }.getOrNull() ?: continue
            val target = File(fontsDir, name)
            // Keep existing identical file mtime intact so Gecko's FontNameCache stays warm.
            if (target.isFile && target.length() == bytes.size.toLong()) {
                continue
            }
            val tmp = File(fontsDir, "$name.tmp")
            runCatching {
                tmp.writeBytes(bytes)
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    target.writeBytes(bytes)
                    tmp.delete()
                }
            }.onFailure {
                tmp.delete()
            }
        }
    }
}
