package com.goodybox.mobile.data.prefs

import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.goodybox.mobile.data.crypto.E2eeCrypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private val Context.goodyboxDataStore by preferencesDataStore(name = "goodybox")

/** 同步引擎所需的游标/会话存取面（生产 = DataStore 实现；纯 JVM 测试 = 内存假件） */
interface SyncPrefs {
    suspend fun token(): String?
    suspend fun syncCursor(): Long
    suspend fun setSyncCursor(v: Long)
    suspend fun lastSyncAt(): Long
    suspend fun setLastSyncAt(v: Long)
    /** 32 字节端到端加密主密钥（null = 未开启 E2EE，兼容历史明文同步与现有单测） */
    suspend fun e2eeKey(): ByteArray? = null
}

/**
 * 用户与同步状态偏好（DataStore）。
 * 凭据口径与桌面端一致：token 只存本机不入仓，密码永不落盘。
 */
class UserPrefs(private val context: Context) : SyncPrefs {

    private val ds = context.applicationContext.goodyboxDataStore

    private object K {
        val SERVER_URL = stringPreferencesKey("server_url")
        val TOKEN = stringPreferencesKey("token")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val USERNAME = stringPreferencesKey("username")
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val DEFAULT_REMIND = intPreferencesKey("default_remind_minutes")
        val CURSOR = longPreferencesKey("sync_cursor")
        val LAST_SYNC = longPreferencesKey("last_sync_at")
        val CA_PEM = stringPreferencesKey("ca_pem")
        val CALENDAR_THEME = stringPreferencesKey("calendar_theme")
        val TODO_SCOPE = stringPreferencesKey("todo_widget_scope")
        val TODO_SHOW_DONE = booleanPreferencesKey("todo_widget_show_done")
        val E2EE_WRAPPED_KEY = stringPreferencesKey("e2ee_wrapped_key")
    }

    companion object {
        // 默认占位地址：部署自建同步服务后在登录页修改为你的实际地址（如 https://<YOUR_SERVER_IP>:<PORT>）
        const val DEFAULT_SERVER_URL = "https://sync.example.com:8443"
        const val DEFAULT_REMIND_MINUTES = 15 // 与桌面默认提前量一致，不随待办同步（PRD §7.3）
    }

    val serverUrlFlow: Flow<String> = ds.data.map { it[K.SERVER_URL] ?: DEFAULT_SERVER_URL }
    val tokenFlow: Flow<String?> = ds.data.map { it[K.TOKEN] }

    /** DataStore 首读完成即发 true——区分「还没读到」与「确实未登录」 */
    val sessionLoadedFlow: Flow<Boolean> = ds.data.map { true }
    val usernameFlow: Flow<String?> = ds.data.map { it[K.USERNAME] }
    val deviceNameFlow: Flow<String> = ds.data.map { it[K.DEVICE_NAME] ?: defaultDeviceName() }
    val defaultRemindFlow: Flow<Int> = ds.data.map { it[K.DEFAULT_REMIND] ?: DEFAULT_REMIND_MINUTES }
    val syncCursorFlow: Flow<Long> = ds.data.map { it[K.CURSOR] ?: 0L }
    val lastSyncFlow: Flow<Long> = ds.data.map { it[K.LAST_SYNC] ?: 0L }

    /** 配色方向（paper/pine/gilt/dusk，默认 paper 与桌面同语义回退） */
    val calendarThemeFlow: Flow<String> = ds.data.map { it[K.CALENDAR_THEME] ?: "paper" }

    /** 待办卡片：范围（today/all，默认今日）与是否显示已完成（默认显示） */
    val todoScopeFlow: Flow<String> = ds.data.map { it[K.TODO_SCOPE] ?: "today" }
    val todoShowDoneFlow: Flow<Boolean> = ds.data.map { it[K.TODO_SHOW_DONE] ?: true }
    val e2eeEnabledFlow: Flow<Boolean> = ds.data.map { !it[K.E2EE_WRAPPED_KEY].isNullOrBlank() }

    @Volatile
    private var cachedE2eeKey: ByteArray? = null

    suspend fun serverUrl(): String = serverUrlFlow.first()
    override suspend fun token(): String? = tokenFlow.first()
    suspend fun deviceId(): String? = ds.data.first()[K.DEVICE_ID]
    suspend fun username(): String? = usernameFlow.first()
    suspend fun deviceName(): String = deviceNameFlow.first()
    suspend fun defaultRemindMinutes(): Int = defaultRemindFlow.first()
    override suspend fun syncCursor(): Long = syncCursorFlow.first()
    override suspend fun lastSyncAt(): Long = lastSyncFlow.first()
    override suspend fun e2eeKey(): ByteArray? {
        cachedE2eeKey?.let { return it }
        val wrapped = ds.data.first()[K.E2EE_WRAPPED_KEY] ?: return null
        val key = withContext(Dispatchers.Default) { E2eeCrypto.unwrapKeyWithKeystore(wrapped) }
        cachedE2eeKey = key
        return key
    }

    /** 设置独立同步加密口令：后台派生 32B 密钥 → Android Keystore 封装落盘 */
    suspend fun setE2eePassphrase(passphrase: String): Boolean {
        val trimmed = passphrase.trim()
        if (trimmed.isEmpty()) {
            clearE2eeKey()
            return true
        }
        val user = username().orEmpty()
        val derived = withContext(Dispatchers.Default) { E2eeCrypto.deriveMasterKey(user, trimmed) }
        if (derived.size != E2eeCrypto.KEY_BYTES) return false
        val wrapped = withContext(Dispatchers.Default) { E2eeCrypto.wrapKeyWithKeystore(derived) }
            ?: return false
        cachedE2eeKey = derived
        ds.edit { it[K.E2EE_WRAPPED_KEY] = wrapped }
        return true
    }

    suspend fun clearE2eeKey() {
        cachedE2eeKey = null
        ds.edit { it.remove(K.E2EE_WRAPPED_KEY) }
    }
    suspend fun caPem(): String? = ds.data.first()[K.CA_PEM]

    /** 随包内置的自建 CA 证书（res/raw/goodybox_ca.crt），供开箱即用 HTTPS 钉扎 */
    fun bundledCaPem(): String? = runCatching {
        val resId = context.resources.getIdentifier("goodybox_ca", "raw", context.packageName)
        if (resId == 0) return null
        context.resources.openRawResource(resId).bufferedReader().use { it.readText() }
            .takeIf { it.contains("BEGIN CERTIFICATE") }
    }.getOrNull()

    /** 生效 CA：用户手动导入优先，否则回退内置自建 CA */
    suspend fun effectiveCaPem(): String? = caPem()?.takeIf { it.isNotBlank() } ?: bundledCaPem()
    suspend fun calendarTheme(): String = calendarThemeFlow.first()
    suspend fun todoScope(): String = todoScopeFlow.first()
    suspend fun todoShowDone(): Boolean = todoShowDoneFlow.first()

    suspend fun saveSession(serverUrl: String, token: String, deviceId: String, username: String) {
        ds.edit {
            it[K.SERVER_URL] = serverUrl
            it[K.TOKEN] = token
            it[K.DEVICE_ID] = deviceId
            it[K.USERNAME] = username
            if (it[K.DEVICE_NAME] == null) it[K.DEVICE_NAME] = defaultDeviceName()
        }
    }

    /** 登出/登录失效清凭据；游标与镜像语义归零由引擎的 wipeLocalData 负责 */
    suspend fun clearSession() {
        ds.edit {
            it.remove(K.TOKEN)
            it.remove(K.DEVICE_ID)
            it.remove(K.USERNAME)
        }
    }

    suspend fun setServerUrl(url: String) = ds.edit { it[K.SERVER_URL] = url }
    suspend fun setDeviceName(name: String) = ds.edit { it[K.DEVICE_NAME] = name.take(64) }
    suspend fun setDefaultRemindMinutes(v: Int) = ds.edit { it[K.DEFAULT_REMIND] = v.coerceIn(0, 720) }
    override suspend fun setSyncCursor(v: Long) {
        ds.edit { it[K.CURSOR] = v }
    }

    override suspend fun setLastSyncAt(v: Long) {
        ds.edit { it[K.LAST_SYNC] = v }
    }
    suspend fun setCaPem(pem: String?) = ds.edit { if (pem.isNullOrBlank()) it.remove(K.CA_PEM) else it[K.CA_PEM] = pem }
    suspend fun setCalendarTheme(id: String) = ds.edit { it[K.CALENDAR_THEME] = id }
    suspend fun setTodoScope(v: String) = ds.edit { it[K.TODO_SCOPE] = if (v == "all") "all" else "today" }
    suspend fun setTodoShowDone(v: Boolean) = ds.edit { it[K.TODO_SHOW_DONE] = v }

    fun defaultDeviceName(): String =
        "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(64)
}
