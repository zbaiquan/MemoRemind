package com.zbaiquan.memoremind.nativeapp.feature.update

import com.zbaiquan.memoremind.nativeapp.BuildConfig
import com.zbaiquan.memoremind.nativeapp.core.config.AppConfig
import com.zbaiquan.memoremind.nativeapp.core.util.Semver
import com.zbaiquan.memoremind.nativeapp.data.model.AppVersionInfo
import com.zbaiquan.memoremind.nativeapp.data.repository.ConfigRepository
import com.zbaiquan.memoremind.nativeapp.di.AppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** 应用内更新管理：GitHub Release + 后端策略双源合并 */
object UpdateManager {

    data class UpdateInfo(
        val version: String,
        val title: String,
        val content: String,
        val downloadUrl: String,
        val force: Boolean,
    )

    /** 待弹窗展示的更新信息（null 表示无） */
    private val _pendingUpdate = MutableStateFlow<UpdateInfo?>(null)
    val pendingUpdate: StateFlow<UpdateInfo?> = _pendingUpdate

    /** 关闭弹窗（用户操作后调用） */
    fun dismiss() {
        _pendingUpdate.value = null
    }

    /** 手动检查更新（忽略间隔/跳过/不再提醒），返回 true 表示发现新版本 */
    suspend fun checkManual(container: AppContainer): Boolean {
        val info = doCheck(container) ?: return false
        _pendingUpdate.value = info
        return true
    }

    /** 自动检查更新：24h 间隔、跳过版本、不再提醒、强制绕过均生效 */
    suspend fun checkAuto(container: AppContainer) {
        val prefs = container.appPrefs
        val lastCheck = prefs.updateLastCheckMsFlow.first()
        if (System.currentTimeMillis() - lastCheck < AppConfig.AUTO_UPDATE_CHECK_INTERVAL_MS) return
        prefs.setUpdateLastCheckMs(System.currentTimeMillis())

        val info = doCheck(container) ?: return

        // 强制更新绕过：标题连点 7 次逃生口，仅当日有效
        if (info.force) {
            val bypassDate = prefs.updateForceBypassDateFlow.first()
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
            if (bypassDate == today) return
        }

        // 非强制：不再提醒 / 跳过此版本
        if (!info.force) {
            if (prefs.updateNoRemindFlow.first()) return
            val skipVersion = prefs.updateSkipVersionFlow.first()
            if (skipVersion != null && skipVersion == info.version) return
        }

        _pendingUpdate.value = info
    }

    /** 执行双源检查并合并，返回最终更新信息（null=无更新） */
    private suspend fun doCheck(container: AppContainer): UpdateInfo? = withContext(Dispatchers.IO) {
        val github = fetchGithubRelease()
        val policy = fetchBackendPolicy(container.configRepository)

        val current = BuildConfig.VERSION_NAME
        val ghNewer = github != null && Semver.isNewer(github.version, current)
        val policyNewer = policy != null && Semver.isNewer(policy.latestVersion, current)

        if (!ghNewer && !policyNewer) return@withContext null

        // 合并：取两者中版本更新的；forceEnabled 来自后端
        val usePolicy = policyNewer && (!ghNewer || Semver.compare(policy!!.latestVersion, github!!.version) >= 0)
        return@withContext if (usePolicy) {
            UpdateInfo(
                version = policy!!.latestVersion,
                title = policy.title.ifBlank { "发现新版本 ${policy.latestVersion}" },
                content = policy.content,
                downloadUrl = policy.downloadUrl,
                force = policy.forceEnabled,
            )
        } else {
            UpdateInfo(
                version = github!!.version,
                title = "发现新版本 ${github.version}",
                content = github.content,
                downloadUrl = github.downloadUrl,
                force = false,
            )
        }
    }

    // ---- GitHub Release 源 ----

    private data class GithubRelease(
        val version: String,
        val content: String,
        val downloadUrl: String,
    )

    private val githubClient = OkHttpClient.Builder()
        .connectTimeout(AppConfig.UPDATE_CHECK_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(AppConfig.UPDATE_CHECK_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    private fun fetchGithubRelease(): GithubRelease? {
        return try {
            val request = Request.Builder()
                .url("https://api.github.com/repos/${AppConfig.UPDATE_GITHUB_OWNER}/${AppConfig.UPDATE_GITHUB_REPO}/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "MemoRemind-Android-Native")
                .build()
            githubClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = (response.body ?: return null).string()
                val json = JSONObject(body)
                val tagName = json.optString("tag_name", "")
                    .removePrefix("v").removePrefix("V")
                if (tagName.isBlank()) return null
                val content = json.optString("body", "")
                val assets = json.optJSONArray("assets")
                var apkUrl = ""
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        val name = asset.optString("name", "")
                        if (name.startsWith(AppConfig.NATIVE_ASSET_PREFIX) && name.endsWith(".apk")) {
                            apkUrl = asset.optString("browser_download_url", "")
                            break
                        }
                    }
                }
                if (apkUrl.isBlank()) return null
                GithubRelease(version = tagName, content = content, downloadUrl = apkUrl)
            }
        } catch (_: Exception) {
            null
        }
    }

    // ---- 后端策略源（失败静默） ----

    private suspend fun fetchBackendPolicy(configRepository: ConfigRepository): AppVersionInfo? {
        return try {
            withTimeoutOrNull(AppConfig.UPDATE_POLICY_TIMEOUT_MS) {
                configRepository.fetchAppVersion()
            }
        } catch (_: Exception) {
            null
        }
    }
}
