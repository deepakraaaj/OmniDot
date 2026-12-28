package com.omnidot.update

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import com.omnidot.BuildConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Each release holds OmniDot-v<version>.apk and the whats-new.json from the app's assets. */
private const val RELEASES = "https://github.com/deepakraaaj/OmniDot/releases/"

/** Looking again each time the app comes on screen would be too often. */
private const val CHECK_EVERY_MS = 10 * 60_000L
private const val RESULT = "com.omnidot.UPDATE_RESULT"
private const val SEEN = "seen"

/** "1.10.0" is newer than "1.9.9". What is not a version number is not newer. */
internal fun isNewer(a: String, b: String): Boolean {
    fun parts(version: String): List<Int>? = version.split('.').map { it.toIntOrNull() ?: return null }
    val x = parts(a) ?: return false
    val y = parts(b) ?: return false
    return (0 until maxOf(x.size, y.size)).map { x.getOrElse(it) { 0 }.compareTo(y.getOrElse(it) { 0 }) }.firstOrNull { it != 0 } == 1
}

/** The version a "latest release" page leads to. Null when nothing is published. */
internal fun versionIn(address: String?): String? =
    address?.substringAfter("/tag/v", "")?.takeIf { Regex("""\d+(\.\d+)*""").matches(it) }

/** What a version brings. Empty when it does not say. */
internal fun readNews(json: String): List<String> = try {
    JSONObject(json).optJSONArray("items")?.let { all -> (0 until minOf(all.length(), 6)).map { all.getString(it) } }.orEmpty()
} catch (_: JSONException) {
    emptyList()
}

private fun <T> ask(address: String, method: String = "GET", follow: Boolean = true, use: (HttpURLConnection) -> T): T {
    val link = URL(address).openConnection() as HttpURLConnection
    try {
        link.connectTimeout = 10_000
        link.readTimeout = 20_000
        link.requestMethod = method
        link.instanceFollowRedirects = follow
        return use(link)
    } finally {
        link.disconnect()
    }
}

/** From where the "latest" page leads: that needs no account and has no request limit. Throws when offline. */
internal fun latestVersion(): String? = ask(RELEASES + "latest", "HEAD", follow = false) { link ->
    if (link.responseCode !in 300..399) throw IOException("HTTP ${link.responseCode}")
    versionIn(link.getHeaderField("Location"))
}

internal fun newsOf(version: String): List<String> = try {
    ask("${RELEASES}download/v$version/whats-new.json") { link ->
        if (link.responseCode == 200) readNews(link.inputStream.bufferedReader().use { it.readText() }) else emptyList()
    }
} catch (_: IOException) {
    emptyList()
}

internal fun updateNotes(context: Context): SharedPreferences = context.getSharedPreferences("updates", Context.MODE_PRIVATE)

enum class Trouble { DOWNLOAD, INSTALL }

/** [version] is newer than this one. [percent] is set while it is being fetched, and 100 while Android installs it. */
data class UpdateState(
    val version: String? = null,
    val news: List<String> = emptyList(),
    val percent: Int? = null,
    val trouble: Trouble? = null,
)

/** Finds a newer version, downloads it and hands it to Android, which refuses one signed by anyone else. */
object Updates {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val now = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = now
    private var checkedAt = 0L
    private val question = MutableStateFlow<Intent?>(null)

    /** Quietly, when the app comes on screen. Offline it is asked again next time. */
    suspend fun look() {
        if (System.currentTimeMillis() - checkedAt < CHECK_EVERY_MS) return
        try { check() } catch (_: IOException) { }
    }

    /** Throws when offline, so "you have the newest" is never said without knowing. */
    suspend fun check(): Boolean {
        val found = withContext(Dispatchers.IO) { latestVersion() }?.takeIf { isNewer(it, BuildConfig.VERSION_NAME) }
        checkedAt = System.currentTimeMillis()
        // Not while one is being installed: the card would name another version than the one on its way.
        if (now.value.percent == null && found != now.value.version) {
            now.value = UpdateState(found)
            if (found != null) scope.launch(Dispatchers.IO) {
                val news = newsOf(found)
                now.update { if (it.version == found) it.copy(news = news) else it }
            }
        }
        return found != null
    }

    /** What this version brought. The same file is published with each release, for the phones still to update. */
    fun newsHere(context: Context): List<String> = readNews(context.assets.open("whats-new.json").bufferedReader().use { it.readText() })

    /** True once after an update, not on a new install. */
    fun justUpdated(context: Context): Boolean {
        val seen = updateNotes(context)
        if (seen.getString(SEEN, null) == BuildConfig.VERSION_NAME) return false
        val app = context.packageManager.getPackageInfo(context.packageName, 0)
        if (app.firstInstallTime != app.lastUpdateTime) return true
        markSeen(context)
        return false
    }

    fun markSeen(context: Context) = updateNotes(context).edit { putString(SEEN, BuildConfig.VERSION_NAME) }

    fun install(context: Context) {
        val app = context.applicationContext
        val version = now.value.version ?: return
        if (now.value.percent != null) return
        now.update { it.copy(percent = 0, trouble = null) }
        scope.launch {
            val trouble = try {
                val apk = withContext(Dispatchers.IO) { download(app, version) }
                now.update { it.copy(percent = 100) }
                try {
                    if (hand(app, apk)) null else Trouble.INSTALL
                } catch (_: IOException) {
                    Trouble.INSTALL
                } catch (_: RuntimeException) {
                    Trouble.INSTALL
                }
            } catch (_: IOException) {
                Trouble.DOWNLOAD
            }
            now.update { it.copy(percent = null, trouble = trouble) }
        }
    }

    /** Shows Android's question while the app is on screen: from the background it would be blocked, and never answered. */
    suspend fun showQuestions(activity: Activity) = question.filterNotNull().collect {
        question.value = null
        activity.startActivity(it)
    }

    private fun download(app: Context, version: String): File {
        val folder = File(app.cacheDir, "updates")
        val apk = File(folder, "OmniDot-v$version.apk")
        // Fetched before, but not installed then.
        if (isUpdate(app, apk)) return apk
        folder.deleteRecursively()
        folder.mkdirs()
        try {
            ask("${RELEASES}download/v$version/${apk.name}") { link ->
                if (link.responseCode != 200) throw IOException("HTTP ${link.responseCode}")
                val size = link.contentLengthLong
                link.inputStream.use { from ->
                    apk.outputStream().use { to ->
                        val part = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = from.read(part)
                            if (n < 0) break
                            to.write(part, 0, n)
                            done += n
                            if (size > 0) now.update { it.copy(percent = (done * 100 / size).toInt().coerceAtMost(99)) }
                        }
                    }
                }
            }
            if (!isUpdate(app, apk)) throw IOException("Not an update")
        } catch (e: IOException) {
            apk.delete()
            throw e
        }
        return apk
    }

    /** A whole APK of this app, newer than the one running. */
    private fun isUpdate(app: Context, apk: File): Boolean {
        val next = (if (apk.exists()) app.packageManager.getPackageArchiveInfo(apk.path, 0) else null) ?: return false
        return next.packageName == app.packageName && PackageInfoCompat.getLongVersionCode(next) > BuildConfig.VERSION_CODE
    }

    /**
     * Android 12 and newer can replace an app that updates itself without asking, once it was allowed to install apps.
     * Otherwise Android answers with a question to show. False when it failed; saying no to the question is not a failure.
     * When it works no answer comes: Android closes the app to replace it.
     */
    private suspend fun hand(app: Context, apk: File): Boolean {
        val installer = app.packageManager.packageInstaller
        val answer = CompletableDeferred<Boolean>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, result: Intent) {
                when (result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    // The answer to the question comes here too.
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        val asked = IntentCompat.getParcelableExtra(result, Intent.EXTRA_INTENT, Intent::class.java)
                        if (asked == null) answer.complete(false) else question.value = asked
                    }
                    PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> answer.complete(true)
                    else -> answer.complete(false)
                }
            }
        }
        ContextCompat.registerReceiver(app, receiver, IntentFilter(RESULT), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            withContext(Dispatchers.IO) {
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(app.packageName)
                    if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                val id = installer.createSession(params)
                installer.openSession(id).use { session ->
                    session.openWrite("omnidot", 0, apk.length()).use { out ->
                        apk.inputStream().use { it.copyTo(out) }
                        session.fsync(out)
                    }
                    // Android writes its answer into the intent.
                    val writable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                    session.commit(
                        PendingIntent.getBroadcast(app, id, Intent(RESULT).setPackage(app.packageName), PendingIntent.FLAG_UPDATE_CURRENT or writable).intentSender,
                    )
                }
            }
            return answer.await()
        } finally {
            question.value = null
            app.unregisterReceiver(receiver)
        }
    }
}
