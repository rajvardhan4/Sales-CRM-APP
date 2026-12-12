package com.salespipeline.dialer.net

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import com.salespipeline.dialer.BuildConfig
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** A newer app version published on GitHub (Releases of the app's own repository). */
data class Release(val name: String, val code: Long, val apkUrl: String, val notes: String, val size: Long)

/**
 * In-app updates without the Play Store.
 * Safety: HTTPS only; the file must be this same app, newer, and signed with this app's own key (checked here, and Android checks again);
 * Android always shows its own "Update?" screen, nothing installs silently. The file is deleted when the app starts again.
 */
object Updates {
    private val APK = Regex("""^sales-pipeline-([0-9][0-9.]*)-(\d+)\.apk$""")
    private const val MAX_BYTES = 150L * 1024 * 1024

    /** Reads GitHub's "latest release" answer. Drafts, pre-releases and releases without our APK are ignored. */
    fun parse(j: JSONObject): Release? {
        if (j.optBoolean("draft") || j.optBoolean("prerelease")) return null
        val assets = j.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val m = APK.find(a.optString("name")) ?: continue
            val url = a.optString("browser_download_url")
            if (url.isBlank()) continue
            return Release(m.groupValues[1], m.groupValues[2].toLong(), url, j.optString("body").trim().take(700), a.optLong("size"))
        }
        return null
    }

    private fun open(url: String): HttpURLConnection {
        require(url.startsWith("https://") || (BuildConfig.LOCAL_HTTP && url.startsWith("http://10.0.2.2"))) { "Updates need a secure address." }
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 20_000; instanceFollowRedirects = true
            setRequestProperty("User-Agent", "SalesPipelineApp")
            setRequestProperty("Accept", "application/vnd.github+json")
        }
    }

    /** The newest release if it is newer than this app, else null. */
    fun check(current: Long = BuildConfig.VERSION_CODE.toLong()): Release? {
        val c = open(BuildConfig.UPDATE_URL)
        try {
            if (c.responseCode == 404) return null
            if (c.responseCode !in 200..299) error("Update check failed (${c.responseCode}).")
            val r = parse(JSONObject(c.inputStream.bufferedReader().use { it.readText() })) ?: return null
            return r.takeIf { it.code > current }
        } finally { c.disconnect() }
    }

    fun folder(context: Context) = File(context.cacheDir, "update")

    /** Downloads the APK into the app's private cache. [progress] gets 0..1. */
    fun download(context: Context, r: Release, progress: (Float) -> Unit): File {
        val dir = folder(context).apply { deleteRecursively(); mkdirs() }
        val out = File(dir, "new.apk")
        val c = open(r.apkUrl)
        try {
            if (c.responseCode !in 200..299) error("Download failed (${c.responseCode}).")
            // A redirect may only lead to another secure address.
            require(c.url.protocol == "https" || BuildConfig.LOCAL_HTTP) { "Updates need a secure address." }
            val total = c.contentLengthLong.takeIf { it > 0 } ?: r.size
            c.inputStream.use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024); var done = 0L; var n: Int
                    while (input.read(buf).also { n = it } >= 0) {
                        o.write(buf, 0, n); done += n
                        if (done > MAX_BYTES) error("The file is too large.")
                        if (total > 0) progress((done.toFloat() / total).coerceAtMost(1f))
                    }
                }
            }
        } catch (e: Exception) { out.delete(); throw e } finally { c.disconnect() }
        verify(context, out)
        return out
    }

    private fun signers(info: android.content.pm.PackageInfo?): Set<String> =
        info?.signingInfo?.apkContentsSigners.orEmpty().map { s -> MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()

    /** Same app, newer, same key. Anything else is deleted and refused. */
    fun verify(context: Context, file: File) {
        val pm = context.packageManager
        val theirs = pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
        val mine = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val problem = when {
            theirs == null -> "The download is not a working app file."
            theirs.packageName != context.packageName -> "The download is a different app."
            theirs.longVersionCode <= mine.longVersionCode -> "The download is not newer than this app."
            signers(theirs).isEmpty() || signers(theirs) != signers(mine) -> "The download is not signed by Sales Pipeline."
            else -> null
        }
        if (problem != null) { file.delete(); error(problem) }
    }

    fun canInstall(context: Context) = context.packageManager.canRequestPackageInstalls()

    /**
     * Opens the phone's own installer with the file, the same as tapping an APK in Files. It asks "Update this app?".
     * Works on Samsung, Xiaomi, Vivo, Oppo and others, where an install session can be stopped by the phone.
     */
    fun install(context: Context, file: File) {
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        val open = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try { context.startActivity(open) } catch (_: android.content.ActivityNotFoundException) { installWithSession(context, file) }
    }

    /** Fallback for phones without an installer screen for files. */
    private fun installWithSession(context: Context, file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(context.packageName) }
        val id = installer.createSession(params)
        installer.openSession(id).use { s ->
            s.openWrite("app.apk", 0, file.length()).use { o -> file.inputStream().use { it.copyTo(o) }; s.fsync(o) }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val done = PendingIntent.getBroadcast(context, id, Intent(context, UpdateReceiver::class.java).setPackage(context.packageName), flags)
            s.commit(done.intentSender)
        }
    }
}

/** Android's answers while installing: show its confirm screen, or say what went wrong. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                confirm?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> Toast.makeText(context, "The update did not finish. Try again: Settings, Check for updates.", Toast.LENGTH_LONG).show()
            else -> Toast.makeText(context, "The update could not be installed. ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""}".trim(), Toast.LENGTH_LONG).show()
        }
    }
}
