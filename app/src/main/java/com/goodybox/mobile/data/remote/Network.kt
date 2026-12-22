package com.goodybox.mobile.data.remote

import com.goodybox.mobile.data.prefs.UserPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.Response as RtResponse
import java.io.ByteArrayInputStream
import java.io.IOException
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/** 401 = 登录失效，客户端必须终止同步会话并要求重新登录（协议 v1.3 §1 契约） */
class LoginExpiredException(message: String = "登录已失效，请重新登录") : IOException(message)

/** 其余非 2xx：携带服务端人类可读文案（{"error": ...}） */
class ApiException(val code: Int, message: String) : IOException(message)

class AuthInterceptor(private val tokenProvider: () -> String?) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val builder = chain.request().newBuilder()
        tokenProvider()?.takeIf { it.isNotBlank() }?.let {
            builder.header("Authorization", "Bearer $it")
        }
        return chain.proceed(builder.build())
    }
}

object Network {
    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
        coerceInputValues = true
        // 服务端 wire 上 deviceId 等字段可能以数字出现（协议未钉死类型），宽松读取
        isLenient = true
    }

    private const val CONNECT_TIMEOUT_SECONDS = 15L
    private const val READ_TIMEOUT_SECONDS = 35L // 必须大于服务端 25s 长轮询挂起（协议 §4.4）

    /** 占位基址：坏地址/坏 CA 回退时请求必然连接失败，以普通 IOException 收场（工单 M1） */
    private const val SAFE_BASE_URL = "http://127.0.0.1/"

    /**
     * 构建 ApiService。baseUrl 与 CA 在登录/导入 CA 时变化，由 Graph 重建实例。
     * caPem 非空时只信任该自建 CA（钉扎），任何 SslError 一律失败不忽略（协议 §6）。
     * 工单 M1 启动防御：落盘的坏地址/坏 CA 曾致 baseUrl()/TrustManager 抛异常 →
     * 登录后崩溃 + 下次启动崩溃循环。现 baseUrl 与 CA 构建全程 runCatching，
     * 失败返回 null，由 Graph 回退安全占位（请求以普通失败收场），不再炸启动链。
     */
    fun createHttpClient(prefs: UserPrefs, tokenProvider: () -> String?): OkHttpClient? {
        val builder = baseClient(tokenProvider)
        val caPem = runBlocking { prefs.effectiveCaPem() }
        if (!caPem.isNullOrBlank()) {
            val pinned = runCatching {
                val trust = caTrustManager(caPem)
                val sslContext = SSLContext.getInstance("TLS")
                sslContext.init(null, arrayOf(trust), null)
                builder.sslSocketFactory(sslContext.socketFactory, trust)
            }.isSuccess
            if (!pinned) return null // 坏 CA 与坏地址同路：交 Graph 回退占位
        }
        return builder.build()
    }

    fun createApi(prefs: UserPrefs, tokenProvider: () -> String?): ApiService? {
        val baseUrl = runCatching {
            runBlocking { prefs.serverUrl() }.trim()
                .takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?.let { if (it.endsWith("/")) it else "$it/" }
                ?.let { it.toHttpUrlOrNull() }
        }.getOrNull() ?: return null

        val client = createHttpClient(prefs, tokenProvider) ?: return null

        return runCatching {
            Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(client)
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(ApiService::class.java)
        }.getOrNull()
    }

    /** 超时与鉴权拦截器齐备的 client 底座（createApi / placeholderApi 共用） */
    private fun baseClient(tokenProvider: () -> String?): OkHttpClient.Builder =
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .addInterceptor(AuthInterceptor(tokenProvider))

    /** createApi 失败时的安全占位：合法基址指向本机，请求必然以普通连接失败收场（工单 M1） */
    fun placeholderApi(tokenProvider: () -> String?): ApiService =
        Retrofit.Builder()
            .baseUrl(SAFE_BASE_URL)
            .client(baseClient(tokenProvider).build())
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(ApiService::class.java)

    /** PEM → 只含该 CA 的 X509TrustManager（自建 CA 体系外一律不信任） */
    fun caTrustManager(pem: String): X509TrustManager {
        val cf = CertificateFactory.getInstance("X.509")
        val cert = cf.generateCertificate(ByteArrayInputStream(pem.toByteArray(Charsets.UTF_8)))
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
        keyStore.setCertificateEntry("goodybox-ca", cert)
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(keyStore) }
        return tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    /** 统一响应收口：非 2xx 解析错误体；401 → LoginExpiredException（桌面同款链路） */
    suspend fun <T> call(block: suspend () -> RtResponse<T>): T {
        try {
            val resp = block()
            if (resp.isSuccessful) return resp.body() ?: throw ApiException(resp.code(), "响应为空（HTTP ${resp.code()}）")
            val errText = runCatching {
                json.decodeFromString<ErrorBody>(resp.errorBody()?.string() ?: "")
            }.getOrNull()?.error
            val msg = errText?.takeIf { it.isNotBlank() } ?: "请求失败（HTTP ${resp.code()}）"
            if (resp.code() == 401) throw LoginExpiredException(if (errText.isNullOrBlank()) "登录已失效，请重新登录" else msg)
            throw ApiException(resp.code(), msg)
        } catch (e: LoginExpiredException) {
            throw e
        } catch (e: ApiException) {
            throw e
        } catch (e: IOException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 协议契约外的响应体（解码失败等）：杀不死 App，按业务错误呈现
            throw ApiException(0, "响应格式异常：${e.message ?: "无法解析"}")
        }
    }
}
