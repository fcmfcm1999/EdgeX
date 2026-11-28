package com.fan.edgex.utils

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.core.content.edit
import com.fan.edgex.BuildConfig
import com.fan.edgex.config.AppConfig
import com.fan.edgex.config.getConfigBool
import com.fan.edgex.license.PremiumActivator
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object UpdateChecker {

    private const val TAG = "UpdateChecker"
    private const val API_URL = "https://api.github.com/repos/fcmfcm1999/EdgeX/releases/latest"
    private const val ALLOWED_RELEASE_URL_PREFIX = "https://github.com/fcmfcm1999/EdgeX/"
    private const val PREF_NAME = "update_checker"
    private const val KEY_LAST_CHECK = "last_check_time"
    private const val KEY_NEXT_RETRY = "next_retry_time"
    private const val KEY_SKIPPED_VERSION = "skipped_version"
    private const val KEY_LAST_NOTIFIED_VERSION = "last_notified_version"
    private const val KEY_ETAG = "github_etag"
    private const val KEY_CACHED_TAG = "cached_tag"
    private const val KEY_CACHED_VERSION = "cached_version"
    private const val KEY_CACHED_BODY = "cached_body"
    private const val KEY_CACHED_URL = "cached_url"
    private const val KEY_LAST_DEX_CHECK = "last_dex_check_time"
    private const val KEY_NEXT_DEX_RETRY = "next_dex_retry_time"
    private const val KEY_LAST_NOTIFIED_DEX_HASH = "last_notified_dex_hash"
    private const val KEY_NOTIFICATION_PERMISSION_ASKED = "notification_permission_asked"

    const val CHECK_INTERVAL_MS = 48L * 60L * 60L * 1000L // 48 hours
    const val RETRY_BACKOFF_MS = 4L * 60L * 60L * 1000L // 4 hours
    private const val CONNECT_TIMEOUT_MS = 6_000
    private const val READ_TIMEOUT_MS = 6_000

    private val MARKDOWN_HEADING_REGEX = Regex("^\\s{0,3}(#{1,3})\\s+(.*)")
    private val MARKDOWN_BULLET_REGEX = Regex("^\\s*[-*]\\s+(.*)")
    private val MARKDOWN_LINK_REGEX = Regex("""\[(.+?)]\((.+?)\)""")
    private val MARKDOWN_INLINE_REGEX = Regex("""\*\*(.+?)\*\*|`(.+?)`""")

    data class ReleaseInfo(
        val tagName: String,
        val versionName: String,
        val body: String,
        val htmlUrl: String,
    )

    private sealed class FetchResult {
        data class Updated(val release: ReleaseInfo, val etag: String?) : FetchResult()
        data object NotModified : FetchResult()
        data object Failed : FetchResult()
    }

    fun isAutoCheckEnabled(context: Context): Boolean =
        context.getConfigBool(AppConfig.AUTO_UPDATE_CHECK, default = true)

    fun hasAskedNotificationPermission(context: Context): Boolean =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_NOTIFICATION_PERMISSION_ASKED, false)

    fun markNotificationPermissionAsked(context: Context) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_NOTIFICATION_PERMISSION_ASKED, true) }
    }

    /**
     * Auto-check on MainActivity launch: respects auto-update toggle, 48h cooldown, and skipped version.
     */
    fun checkOnLaunch(activity: Activity, onUpdateAvailable: (ReleaseInfo) -> Unit) {
        if (!isAutoCheckEnabled(activity)) return
        val prefs = activity.getSharedPreferences(PREF_NAME, Activity.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!shouldRunBackgroundCheck(
                nowMs = now,
                lastCheckMs = prefs.getLong(KEY_LAST_CHECK, 0L),
                nextRetryMs = prefs.getLong(KEY_NEXT_RETRY, 0L),
            )
        ) {
            return
        }

        Thread({
            val release = fetchAndCacheRelease(activity.applicationContext, now) ?: return@Thread
            val skipped = prefs.getString(KEY_SKIPPED_VERSION, null)
            if (release.tagName == skipped) return@Thread
            if (!isNewer(release.versionName, BuildConfig.VERSION_NAME)) return@Thread
            prefs.edit { putString(KEY_LAST_NOTIFIED_VERSION, release.tagName) }
            activity.runOnUiThread { onUpdateAvailable(release) }
        }, "EdgeXLaunchUpdateCheck").start()
    }

    /**
     * Manual check: ignores cooldown and skipped version.
     */
    fun checkNow(activity: Activity, onResult: (ReleaseInfo?) -> Unit) {
        Thread({
            val release = fetchLatestReleaseSync(etag = null).let { result ->
                when (result) {
                    is FetchResult.Updated -> {
                        saveReleaseCache(activity.applicationContext, result.release, result.etag, System.currentTimeMillis())
                        result.release
                    }
                    else -> null
                }
            }
            activity.runOnUiThread {
                onResult(release?.takeIf { isNewer(it.versionName, BuildConfig.VERSION_NAME) })
            }
        }, "EdgeXManualUpdateCheck").start()
    }

    /**
     * Background check for EdgeX GitHub Releases (blocking; invoke on worker thread).
     * Returns a [ReleaseInfo] only when a notification should be posted.
     */
    fun checkAppUpdateInBackground(context: Context, force: Boolean = false): ReleaseInfo? {
        if (!force && !isAutoCheckEnabled(context)) return null
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!force && !shouldRunBackgroundCheck(
                nowMs = now,
                lastCheckMs = prefs.getLong(KEY_LAST_CHECK, 0L),
                nextRetryMs = prefs.getLong(KEY_NEXT_RETRY, 0L),
            )
        ) {
            return null
        }

        val release = fetchAndCacheRelease(context, now) ?: return null
        val skipped = prefs.getString(KEY_SKIPPED_VERSION, null)
        val lastNotified = if (force) null else prefs.getString(KEY_LAST_NOTIFIED_VERSION, null)
        if (!shouldNotifyRelease(
                releaseTag = release.tagName,
                releaseVersion = release.versionName,
                currentVersion = BuildConfig.VERSION_NAME,
                skippedTag = skipped,
                lastNotifiedTag = lastNotified,
            )
        ) {
            return null
        }

        prefs.edit { putString(KEY_LAST_NOTIFIED_VERSION, release.tagName) }
        return release
    }

    /**
     * Background check for Supporter Extras (Premium DEX) updates (blocking; invoke on worker thread).
     * Returns a [PremiumActivator.DexUpdateInfo] only when a notification should be posted.
     */
    fun checkDexUpdateInBackground(context: Context, force: Boolean = false): PremiumActivator.DexUpdateInfo? {
        if (!force && !isAutoCheckEnabled(context)) return null
        if (!PremiumActivator.isInstalled(context)) return null
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!force && !shouldRunBackgroundCheck(
                nowMs = now,
                lastCheckMs = prefs.getLong(KEY_LAST_DEX_CHECK, 0L),
                nextRetryMs = prefs.getLong(KEY_NEXT_DEX_RETRY, 0L),
            )
        ) {
            return null
        }

        val result = PremiumActivator.checkInstalledDexUpdate(context.applicationContext)
        return result.fold(
            onSuccess = { status ->
                prefs.edit {
                    putLong(KEY_LAST_DEX_CHECK, now)
                    putLong(KEY_NEXT_DEX_RETRY, 0L)
                }
                when (status) {
                    is PremiumActivator.DexUpdateStatus.Available -> {
                        val lastNotifiedHash = if (force) null else prefs.getString(KEY_LAST_NOTIFIED_DEX_HASH, null)
                        if (!shouldNotifyDexUpdate(status.info.hashPrefix, lastNotifiedHash)) {
                            null
                        } else {
                            prefs.edit { putString(KEY_LAST_NOTIFIED_DEX_HASH, status.info.hashPrefix) }
                            status.info
                        }
                    }
                    else -> null
                }
            },
            onFailure = { error ->
                Log.w(TAG, "Background DEX update check failed: ${error.message}")
                prefs.edit { putLong(KEY_NEXT_DEX_RETRY, now + RETRY_BACKOFF_MS) }
                null
            },
        )
    }

    fun skipVersion(context: Context, release: ReleaseInfo) {
        skipVersion(context, release.tagName)
    }

    fun skipVersion(context: Context, tagName: String) {
        if (tagName.isBlank()) return
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit { putString(KEY_SKIPPED_VERSION, tagName) }
    }

    fun clearLastNotifiedDex(context: Context) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit { remove(KEY_LAST_NOTIFIED_DEX_HASH) }
    }

    fun isLastNotifiedReleaseInstalled(context: Context): Boolean {
        val lastNotified = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_NOTIFIED_VERSION, null)
            ?.removePrefix("v")
            ?: return true
        return !isNewer(lastNotified, BuildConfig.VERSION_NAME)
    }

    internal fun parseMarkdownHeading(line: String): Pair<Int, String>? {
        val match = MARKDOWN_HEADING_REGEX.matchEntire(line) ?: return null
        return match.groupValues[1].length to match.groupValues[2]
    }

    internal fun shouldRunBackgroundCheck(
        nowMs: Long,
        lastCheckMs: Long,
        nextRetryMs: Long,
        intervalMs: Long = CHECK_INTERVAL_MS,
    ): Boolean {
        if (nextRetryMs > 0L && nowMs < nextRetryMs) return false
        if (lastCheckMs <= 0L) return true
        return nowMs - lastCheckMs >= intervalMs
    }

    internal fun shouldNotifyRelease(
        releaseTag: String,
        releaseVersion: String,
        currentVersion: String,
        skippedTag: String?,
        lastNotifiedTag: String?,
    ): Boolean {
        if (releaseTag.isBlank() || releaseVersion.isBlank()) return false
        if (releaseTag == skippedTag) return false
        if (releaseTag == lastNotifiedTag) return false
        return isNewer(releaseVersion, currentVersion)
    }

    internal fun shouldNotifyDexUpdate(
        remoteHashPrefix: String,
        lastNotifiedHashPrefix: String?,
    ): Boolean {
        if (remoteHashPrefix.isBlank()) return false
        return !remoteHashPrefix.equals(lastNotifiedHashPrefix, ignoreCase = true)
    }

    internal fun isAllowedReleaseUrl(url: String): Boolean =
        url.startsWith(ALLOWED_RELEASE_URL_PREFIX)

    internal fun summarizeMarkdownForNotification(markdown: String, maxLength: Int = 240): String {
        val cleanedLines = markdown
            .replace("\r\n", "\n")
            .lines()
            .mapNotNull { raw ->
                val trimmed = raw.trim()
                if (trimmed.isEmpty()) return@mapNotNull null
                val withoutHeading = parseMarkdownHeading(trimmed)?.second ?: trimmed
                val withoutBullet = MARKDOWN_BULLET_REGEX.matchEntire(withoutHeading)?.let { "• ${it.groupValues[1]}" }
                    ?: withoutHeading
                val withoutLinks = MARKDOWN_LINK_REGEX.replace(withoutBullet) { it.groupValues[1] }
                val plain = MARKDOWN_INLINE_REGEX.replace(withoutLinks) { m ->
                    m.groupValues[1].ifEmpty { m.groupValues[2] }
                }.trim()
                plain.takeIf { it.isNotEmpty() }
            }
        val joined = cleanedLines.joinToString("\n")
        if (joined.length <= maxLength) return joined
        return joined.take((maxLength - 1).coerceAtLeast(1)).trimEnd() + "…"
    }

    /**
     * Extracts the localized section from a bilingual release body.
     *
     * Format expected in the GitHub release body:
     *   <!-- EN -->
     *   English content...
     *   <!-- ZH -->
     *   中文内容...
     *
     * The markers can appear in either order. If no markers are found the full
     * body is returned as-is (backwards compatible with single-language releases).
     */
    fun extractLocalizedBody(body: String, context: Context): String {
        val enMarker = "<!-- EN -->"
        val zhMarker = "<!-- ZH -->"
        val enIdx = body.indexOf(enMarker)
        val zhIdx = body.indexOf(zhMarker)
        if (enIdx == -1 && zhIdx == -1) return body

        @Suppress("DEPRECATION")
        val isZh = context.resources.configuration.locales[0].language == "zh"
        return if (isZh) {
            if (zhIdx == -1) return body
            val start = zhIdx + zhMarker.length
            val end = if (enIdx != -1 && enIdx > zhIdx) enIdx else body.length
            body.substring(start, end).trim()
        } else {
            if (enIdx == -1) return body
            val start = enIdx + enMarker.length
            val end = if (zhIdx != -1 && zhIdx > enIdx) zhIdx else body.length
            body.substring(start, end).trim()
        }
    }

    private fun fetchAndCacheRelease(context: Context, nowMs: Long): ReleaseInfo? {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val cachedEtag = prefs.getString(KEY_ETAG, null)
        return when (val result = fetchLatestReleaseSync(cachedEtag)) {
            is FetchResult.Updated -> {
                saveReleaseCache(context, result.release, result.etag, nowMs)
                result.release
            }
            FetchResult.NotModified -> {
                prefs.edit {
                    putLong(KEY_LAST_CHECK, nowMs)
                    putLong(KEY_NEXT_RETRY, 0L)
                }
                readCachedRelease(context)
            }
            FetchResult.Failed -> {
                prefs.edit { putLong(KEY_NEXT_RETRY, nowMs + RETRY_BACKOFF_MS) }
                null
            }
        }
    }

    private fun saveReleaseCache(context: Context, release: ReleaseInfo, etag: String?, nowMs: Long) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit {
            putLong(KEY_LAST_CHECK, nowMs)
            putLong(KEY_NEXT_RETRY, 0L)
            if (!etag.isNullOrBlank()) putString(KEY_ETAG, etag)
            putString(KEY_CACHED_TAG, release.tagName)
            putString(KEY_CACHED_VERSION, release.versionName)
            putString(KEY_CACHED_BODY, release.body)
            putString(KEY_CACHED_URL, release.htmlUrl)
        }
    }

    private fun readCachedRelease(context: Context): ReleaseInfo? {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val tag = prefs.getString(KEY_CACHED_TAG, null).orEmpty()
        val version = prefs.getString(KEY_CACHED_VERSION, null).orEmpty()
        val body = prefs.getString(KEY_CACHED_BODY, "").orEmpty()
        val url = prefs.getString(KEY_CACHED_URL, null).orEmpty()
        if (tag.isBlank() || version.isBlank()) return null
        return ReleaseInfo(tag, version, body, url)
    }

    private fun fetchLatestReleaseSync(etag: String?): FetchResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(API_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.github.v3+json")
                if (!etag.isNullOrBlank()) {
                    setRequestProperty("If-None-Match", etag)
                }
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
            }
            when (val code = conn.responseCode) {
                HttpURLConnection.HTTP_NOT_MODIFIED -> FetchResult.NotModified
                HttpURLConnection.HTTP_OK -> {
                    val json = JSONObject(conn.inputStream.bufferedReader().readText())
                    val tagName = json.optString("tag_name", "")
                    val body = json.optString("body", "")
                    val htmlUrl = json.optString("html_url", "")
                    val versionName = tagName.removePrefix("v")
                    if (tagName.isBlank() || versionName.isBlank()) {
                        FetchResult.Failed
                    } else {
                        FetchResult.Updated(
                            release = ReleaseInfo(tagName, versionName, body, htmlUrl),
                            etag = conn.getHeaderField("ETag"),
                        )
                    }
                }
                else -> {
                    Log.w(TAG, "GitHub API returned $code")
                    FetchResult.Failed
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Update check failed", e)
            FetchResult.Failed
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Compare two version strings (e.g. "1.2.3" vs "1.1").
     * Returns true if [remote] is strictly newer than [local].
     */
    internal fun isNewer(remote: String, local: String): Boolean {
        val r = remote.split(".").map { it.toIntOrNull() ?: 0 }
        val l = local.split(".").map { it.toIntOrNull() ?: 0 }
        val len = maxOf(r.size, l.size)
        for (i in 0 until len) {
            val rv = r.getOrElse(i) { 0 }
            val lv = l.getOrElse(i) { 0 }
            if (rv > lv) return true
            if (rv < lv) return false
        }
        return false
    }
}
