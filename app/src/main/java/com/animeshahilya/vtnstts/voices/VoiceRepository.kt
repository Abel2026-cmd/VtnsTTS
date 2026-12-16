package com.animeshahilya.vtnstts.voices

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.animeshahilya.vtnstts.engine.VtnsEngineManager
import com.animeshahilya.vtnstts.engine.VtnsNative
import org.json.JSONArray
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

private const val COPY_BUF_BYTES = 256 * 1024

data class ImportProgress(
    val stage: String,
    val filesCopied: Int,
)

data class ImportResult(
    val importedVoices: List<ImportedVoice>,
    val installDirName: String,
)

object VoiceRepository {

    private val knownVoiceDirs = setOf(
        "data-paul",
        "data-kate",
        "data-juli",
        "data-julie",
        "data-jame",
        "data-violeta",
    )

    private val lowercaseDirs = setOf(
        "dict-eng",
        "dict-spa",
        "mc_idx_tbl",
        "dat",
        "ttsdata",
        "dist_tbl",
        "tree",
        "tree3",
        "duration",
        "pitch",
        "vtml",
    )

    private val voicesCacheLock = Any()
    @Volatile
    private var cachedVoicesBasePath: String? = null
    @Volatile
    private var cachedVoicesList: List<ImportedVoice>? = null

    fun invalidateVoiceCache() {
        synchronized(voicesCacheLock) {
            cachedVoicesBasePath = null
            cachedVoicesList = null
        }
    }

    fun voicesBaseDir(context: Context): File =
        File(context.applicationContext.filesDir, "voices").apply { mkdirs() }

    fun listVoices(context: Context): List<ImportedVoice> {
        val base = voicesBaseDir(context)
        val basePath = base.absolutePath
        cachedVoicesList?.let { cached ->
            if (cachedVoicesBasePath == basePath) return cached
        }
        synchronized(voicesCacheLock) {
            cachedVoicesList?.let { cached ->
                if (cachedVoicesBasePath == basePath) return cached
            }
            val raw = VtnsNative.nativeScanVoices(basePath)
            val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
            val list = ArrayList<ImportedVoice>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val rootPath = o.optString("root")
                val installFolderName = relativeInstallName(base, File(rootPath))
                list.add(
                    ImportedVoice(
                        id = o.optString("id"),
                        key = o.optString("key"),
                        name = o.optString("name"),
                        label = o.optString("label"),
                        langTag = o.optString("lang"),
                        era = o.optString("era"),
                        rootPath = rootPath,
                        dirName = o.optString("dir"),
                        isSpa = o.optBoolean("isSpa", false),
                        installFolderName = installFolderName,
                    )
                )
            }
            cachedVoicesBasePath = basePath
            cachedVoicesList = list
            return list
        }
    }

    private fun relativeInstallName(base: File, root: File): String {
        val baseNorm = base.canonicalPath.trimEnd(File.separatorChar) + File.separator
        val rootNorm = root.canonicalPath
        val rel = if (rootNorm.startsWith(baseNorm)) {
            rootNorm.removePrefix(baseNorm)
        } else {
            root.name
        }
        return rel.replace(File.separatorChar, '/')
    }

    /** Removes the install directory (or single voice data dir if multiple voices share an install). */
    fun removeVoice(context: Context, voice: ImportedVoice) {
        invalidateVoiceCache()
        val rootDir = File(voice.rootPath)
        VtnsEngineManager.invalidateIfLoadedRoot(voice.rootPath)
        val voicesInRoot = listVoices(context).filter { it.rootPath == voice.rootPath }
        if (voicesInRoot.size <= 1) {
            rootDir.deleteRecursively()
            // Clean up empty parent wrapper dir if nested.
            val base = voicesBaseDir(context)
            var cur = rootDir.parentFile
            while (cur != null && cur != base && (cur.listFiles()?.isEmpty() == true)) {
                cur.delete()
                cur = cur.parentFile
            }
        } else {
            File(rootDir, "data-${voice.dirName}").deleteRecursively()
        }
        invalidateVoiceCache()
    }

    fun importFromZip(
        context: Context,
        uri: Uri,
        onProgress: (ImportProgress) -> Unit,
    ): ImportResult {
        val resolver = context.applicationContext.contentResolver
        val displayName = queryDisplayName(context, uri) ?: "voice-import"
        val staging = File(context.applicationContext.cacheDir, "vtns-import-${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            onProgress(ImportProgress("Reading ZIP archive...", 0))
            val stagingCanon = staging.canonicalPath + File.separator
            val copied = tryExtractZipRandomAccess(resolver, uri, staging, stagingCanon, onProgress)
                ?: extractZipStreaming(resolver, uri, staging, stagingCanon, onProgress)
            return finalizeStaging(context, staging, stripExt(displayName), onProgress, copied)
        } finally {
            staging.deleteRecursively()
        }
    }

    /** Fast single-pass extraction via central directory when `uri` resolves to a seekable file descriptor. */
    private fun tryExtractZipRandomAccess(
        resolver: android.content.ContentResolver,
        uri: Uri,
        staging: File,
        stagingCanon: String,
        onProgress: (ImportProgress) -> Unit,
    ): Int? {
        val pfd = runCatching { resolver.openFileDescriptor(uri, "r") }.getOrNull() ?: return null
        return pfd.use { fd ->
            val fdFile = File("/proc/self/fd/${fd.fd}")
            if (!fdFile.canRead()) return@use null
            val zip = runCatching { ZipFile(fdFile) }.getOrNull() ?: return@use null
            zip.use { zf ->
                val rawEntries = zf.entries()
                val allNames = ArrayList<String>()
                val candidates = ArrayList<Pair<java.util.zip.ZipEntry, String>>()
                while (rawEntries.hasMoreElements()) {
                    val entry = rawEntries.nextElement()
                    val norm = normalizeZipPath(entry.name)
                    if (norm.isNotEmpty() && !entry.isDirectory) {
                        allNames.add(norm)
                        candidates.add(entry to norm)
                    }
                }
                val installPrefixes = findInstallPrefixesFromPaths(allNames)
                if (installPrefixes.isEmpty()) {
                    throw IllegalArgumentException(
                        "No VoiceText voice install found in ZIP. Expected data-common/ and at least one data-<voice>/M16/dblist.idx."
                    )
                }
                val buf = ByteArray(COPY_BUF_BYTES)
                var copied = 0
                for ((entry, norm) in candidates) {
                    val matched = matchUnderInstall(norm, installPrefixes) ?: continue
                    val outFile = safeStageTarget(staging, stagingCanon, matched, entry.name)
                    zf.getInputStream(entry).use { zin -> copyStream(zin, outFile, buf) }
                    copied++
                    if (copied % 10 == 0 || copied == 1) {
                        onProgress(ImportProgress("Extracting voice files...", copied))
                    }
                }
                copied
            }
        }
    }

    private fun extractZipStreaming(
        resolver: android.content.ContentResolver,
        uri: Uri,
        staging: File,
        stagingCanon: String,
        onProgress: (ImportProgress) -> Unit,
    ): Int {
        val allEntries = ArrayList<String>()
        resolver.openInputStream(uri)?.use { stream ->
            ZipInputStream(BufferedInputStream(stream, COPY_BUF_BYTES)).use { zin ->
                while (true) {
                    val entry = zin.nextEntry ?: break
                    val norm = normalizeZipPath(entry.name)
                    if (norm.isNotEmpty() && !entry.isDirectory) {
                        allEntries.add(norm)
                    }
                    zin.closeEntry()
                }
            }
        } ?: throw IllegalStateException("Could not open the selected archive.")

        val installPrefixes = findInstallPrefixesFromPaths(allEntries)
        if (installPrefixes.isEmpty()) {
            throw IllegalArgumentException(
                "No VoiceText voice install found in ZIP. Expected data-common/ and at least one data-<voice>/M16/dblist.idx."
            )
        }

        var copied = 0
        resolver.openInputStream(uri)?.use { stream ->
            ZipInputStream(BufferedInputStream(stream, COPY_BUF_BYTES)).use { zin ->
                val buf = ByteArray(COPY_BUF_BYTES)
                while (true) {
                    val entry = zin.nextEntry ?: break
                    val norm = normalizeZipPath(entry.name)
                    if (entry.isDirectory || norm.isEmpty()) {
                        zin.closeEntry()
                        continue
                    }
                    val matched = matchUnderInstall(norm, installPrefixes)
                    if (matched != null) {
                        val outFile = safeStageTarget(staging, stagingCanon, matched, entry.name)
                        copyStream(zin, outFile, buf)
                        copied++
                        if (copied % 10 == 0 || copied == 1) {
                            onProgress(ImportProgress("Extracting voice files...", copied))
                        }
                    }
                    zin.closeEntry()
                }
            }
        }
        return copied
    }

    private fun safeStageTarget(staging: File, stagingCanon: String, matched: String, rawEntryName: String): File {
        val outFile = File(staging, matched)
        if (!outFile.canonicalPath.startsWith(stagingCanon)) {
            throw SecurityException("Unsafe ZIP path: $rawEntryName")
        }
        return outFile
    }

    fun importFromFolder(
        context: Context,
        treeUri: Uri,
        onProgress: (ImportProgress) -> Unit,
    ): ImportResult {
        val rootDoc = DocumentFile.fromTreeUri(context.applicationContext, treeUri)
            ?: throw IllegalStateException("Could not open the selected folder.")
        val displayName = rootDoc.name ?: "voice-folder"
        val staging = File(context.applicationContext.cacheDir, "vtns-import-${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            onProgress(ImportProgress("Scanning selected folder...", 0))
            val installDocs = findInstallDocRoots(rootDoc)
            if (installDocs.isEmpty()) {
                throw IllegalArgumentException(
                    "Selected folder does not contain data-common and a voice folder (such as data-paul/M16)."
                )
            }
            val resolver = context.applicationContext.contentResolver
            var copied = 0
            val multiple = installDocs.size > 1
            for ((idx, installPair) in installDocs.withIndex()) {
                val (relLabel, docDir) = installPair
                val targetBase = if (multiple) {
                    val clean = sanitizeSlug(relLabel).ifBlank { "voice-$idx" }
                    File(staging, clean)
                } else {
                    staging
                }
                for (child in docDir.listFiles()) {
                    val cname = child.name?.lowercase(Locale.ROOT) ?: continue
                    if (!child.isDirectory) continue
                    if (cname == "data-common" || cname in knownVoiceDirs) {
                        copied = copyDocTree(
                            resolver = resolver,
                            src = child,
                            dst = File(targetBase, cname),
                            isUnderVoice = cname in knownVoiceDirs,
                            depthFromVoice = 0,
                            copiedSoFar = copied,
                            onProgress = onProgress,
                        )
                    }
                }
            }
            return finalizeStaging(context, staging, displayName, onProgress, copied)
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun finalizeStaging(
        context: Context,
        staging: File,
        requestedName: String,
        onProgress: (ImportProgress) -> Unit,
        copied: Int,
    ): ImportResult {
        onProgress(ImportProgress("Verifying voice database...", copied))
        val scannedRaw = VtnsNative.nativeScanVoices(staging.absolutePath)
        val arr = runCatching { JSONArray(scannedRaw) }.getOrNull()
        if (arr == null || arr.length() == 0) {
            throw IllegalArgumentException(
                "No valid VoiceText voice found (check that data-common and M16/dblist.idx are intact)."
            )
        }
        // Probe opening every discovered voice in staging before moving to permanent storage.
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            VtnsEngineManager.probeInstall(
                rootPath = o.getString("root"),
                dirName = o.getString("dir"),
                isSpa = o.optBoolean("isSpa", false),
            )
        }

        val base = voicesBaseDir(context)
        val slug = sanitizeSlug(requestedName).ifBlank { "voice" }
        var dest = File(base, slug)
        var n = 2
        while (dest.exists()) {
            dest = File(base, "$slug-$n")
            n++
        }
        moveDir(staging, dest)
        invalidateVoiceCache()

        // Scan committed dir to return canonical final ImportedVoice objects.
        val committedRaw = VtnsNative.nativeScanVoices(dest.absolutePath)
        val committedArr = JSONArray(committedRaw)
        val out = ArrayList<ImportedVoice>(committedArr.length())
        for (i in 0 until committedArr.length()) {
            val o = committedArr.getJSONObject(i)
            out.add(
                ImportedVoice(
                    id = o.optString("id"),
                    key = o.optString("key"),
                    name = o.optString("name"),
                    label = o.optString("label"),
                    langTag = o.optString("lang"),
                    era = o.optString("era"),
                    rootPath = o.optString("root"),
                    dirName = o.optString("dir"),
                    isSpa = o.optBoolean("isSpa", false),
                    installFolderName = relativeInstallName(base, File(o.optString("root"))),
                )
            )
        }
        return ImportResult(importedVoices = out, installDirName = dest.name)
    }

    private fun moveDir(src: File, dst: File) {
        if (src.renameTo(dst)) return
        dst.mkdirs()
        for (child in src.listFiles().orEmpty()) {
            val target = File(dst, child.name)
            if (child.isDirectory) {
                moveDir(child, target)
            } else {
                child.copyTo(target, overwrite = true)
            }
        }
    }

    private fun findInstallDocRoots(dir: DocumentFile): List<Pair<String, DocumentFile>> {
        val found = ArrayList<Pair<String, DocumentFile>>()
        fun walk(cur: DocumentFile, label: String, depth: Int) {
            val children = cur.listFiles()
            var hasCommon = false
            var hasVoice = false
            for (c in children) {
                if (!c.isDirectory) continue
                val n = c.name?.lowercase(Locale.ROOT) ?: continue
                if (n == "data-common") hasCommon = true
                if (n in knownVoiceDirs && hasM16Index(c)) hasVoice = true
            }
            if (hasCommon && hasVoice) {
                found.add(label to cur)
                return
            }
            if (depth < 2) {
                for (c in children) {
                    if (!c.isDirectory) continue
                    val cname = c.name ?: continue
                    val lower = cname.lowercase(Locale.ROOT)
                    if (lower.startsWith(".") || lower == "data-common" || lower in knownVoiceDirs) continue
                    walk(c, if (label.isEmpty()) cname else "$label/$cname", depth + 1)
                }
            }
        }
        walk(dir, dir.name ?: "voice", 0)
        return found
    }

    private fun hasM16Index(voiceDir: DocumentFile): Boolean {
        val m16 = voiceDir.listFiles().firstOrNull {
            it.isDirectory && it.name.equals("M16", ignoreCase = true)
        } ?: return false
        return m16.listFiles().any { !it.isDirectory && it.name.equals("dblist.idx", ignoreCase = true) }
    }

    private fun copyDocTree(
        resolver: android.content.ContentResolver,
        src: DocumentFile,
        dst: File,
        isUnderVoice: Boolean,
        depthFromVoice: Int,
        copiedSoFar: Int,
        onProgress: (ImportProgress) -> Unit,
    ): Int {
        dst.mkdirs()
        var count = copiedSoFar
        val buf = ByteArray(64 * 1024)
        for (child in src.listFiles()) {
            val rawName = child.name ?: continue
            if (child.isDirectory) {
                val fixedDir = normalizeSubdirName(rawName, isUnderVoice && depthFromVoice == 0)
                count = copyDocTree(
                    resolver = resolver,
                    src = child,
                    dst = File(dst, fixedDir),
                    isUnderVoice = isUnderVoice,
                    depthFromVoice = depthFromVoice + 1,
                    copiedSoFar = count,
                    onProgress = onProgress,
                )
            } else {
                val outFile = File(dst, rawName)
                resolver.openInputStream(child.uri)?.use { input ->
                    copyStream(input, outFile, buf)
                } ?: throw IllegalStateException("Failed to read $rawName")
                count++
                if (count % 10 == 0 || count == 1) {
                    onProgress(ImportProgress("Copying voice files...", count))
                }
            }
        }
        return count
    }

    private fun copyStream(input: InputStream, outFile: File, buf: ByteArray) {
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { fos ->
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                fos.write(buf, 0, n)
            }
        }
    }

    internal fun normalizeZipPath(raw: String): String {
        val parts = raw.replace('\\', '/').split('/')
        val clean = ArrayList<String>(parts.size)
        for (p in parts) {
            if (p.isEmpty() || p == ".") continue
            if (p == "..") throw SecurityException("Unsafe ZIP path traversal: $raw")
            clean.add(p)
        }
        return clean.joinToString("/")
    }

    internal fun findInstallPrefixesFromPaths(paths: List<String>): List<String> {
        val hasCommon = HashSet<String>()
        val hasVoice = HashSet<String>()
        for (p in paths) {
            val segs = p.split('/')
            for (i in segs.indices) {
                val low = segs[i].lowercase(Locale.ROOT)
                if (low == "data-common" && i + 1 < segs.size) {
                    hasCommon.add(segs.take(i).joinToString("/"))
                } else if (low in knownVoiceDirs && i + 2 < segs.size &&
                    segs[i + 1].equals("M16", ignoreCase = true) &&
                    segs[i + 2].equals("dblist.idx", ignoreCase = true)
                ) {
                    hasVoice.add(segs.take(i).joinToString("/"))
                }
            }
        }
        return hasCommon.intersect(hasVoice).sorted()
    }

    internal fun matchUnderInstall(normPath: String, prefixes: List<String>): String? {
        val multi = prefixes.size > 1
        for ((idx, pref) in prefixes.withIndex()) {
            val rest = if (pref.isEmpty()) {
                normPath
            } else {
                val prefSlash = "$pref/"
                if (!normPath.startsWith(prefSlash)) continue
                normPath.removePrefix(prefSlash)
            }
            val segs = rest.split('/')
            val top = segs.firstOrNull()?.lowercase(Locale.ROOT) ?: continue
            if (top != "data-common" && top !in knownVoiceDirs) continue
            val isVoice = top in knownVoiceDirs
            val outSegs = segs.mapIndexed { i, seg ->
                when {
                    i == 0 -> top
                    isVoice && i == 1 && seg.equals("M16", ignoreCase = true) -> "M16"
                    i < segs.lastIndex -> normalizeSubdirName(seg, isVoice && i == 1)
                    else -> seg
                }
            }
            val relOut = outSegs.joinToString("/")
            return if (multi) {
                val name = sanitizeSlug(pref.substringAfterLast('/')).ifBlank { "install-$idx" }
                "$name/$relOut"
            } else {
                relOut
            }
        }
        return null
    }

    private fun normalizeSubdirName(seg: String, expectM16: Boolean): String {
        val low = seg.lowercase(Locale.ROOT)
        if (expectM16 && low == "m16") return "M16"
        return if (low in lowercaseDirs) low else seg
    }

    private fun sanitizeSlug(raw: String): String =
        raw.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9._-]+"), "-").trim('-', '.')

    private fun stripExt(name: String): String =
        name.substringBeforeLast('.').ifBlank { name }

    private fun queryDisplayName(context: Context, uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
}
