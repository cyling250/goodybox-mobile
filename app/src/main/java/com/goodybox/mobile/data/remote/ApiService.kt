package com.goodybox.mobile.data.remote

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/** 端点清单与语义 = 协议 v1.3 §2/§4（9 端点，推送注册端点已在 v1.3 移除）；
 *  changePassword/devices/revokeDevice/health 四端点：协议 v1.3 对齐预留，客户端一期未调用 */
interface ApiService {
    @POST("api/v1/auth/register")
    suspend fun register(@Body body: AuthRequest): Response<AuthResponse>

    @POST("api/v1/auth/login")
    suspend fun login(@Body body: AuthRequest): Response<AuthResponse>

    @POST("api/v1/auth/logout")
    suspend fun logout(@Body body: EmptyBody): Response<OkResponse>

    @POST("api/v1/auth/password")
    suspend fun changePassword(@Body body: PasswordRequest): Response<AuthResponse>

    @GET("api/v1/devices")
    suspend fun devices(): Response<DevicesResponse>

    @DELETE("api/v1/devices/{id}")
    suspend fun revokeDevice(@Path("id") id: String): Response<OkResponse>

    @GET("api/v1/sync/pull")
    suspend fun pull(@Query("cursor") cursor: Long, @Query("limit") limit: Int = 200): Response<PullResponse>

    @POST("api/v1/sync/push")
    suspend fun push(@Body body: PushRequest): Response<PushResponse>

    @GET("api/v1/sync/wait")
    suspend fun wait(@Query("cursor") cursor: Long): Response<WaitResponse>

    @GET("api/v1/health")
    suspend fun health(): Response<OkResponse>

    @GET("api/v1/updates/latest")
    suspend fun latestUpdate(@Query("platform") platform: String = "android"): Response<UpdateManifest>

    @POST("api/v1/relay/jobs")
    suspend fun createRelayJob(@Body body: CreateRelayJobRequest): Response<RelayJobDto>

    @GET("api/v1/relay/jobs")
    suspend fun listRelayJobs(@Query("limit") limit: Int = 30): Response<RelayJobListResponse>

    @GET("api/v1/relay/wait")
    suspend fun waitRelay(
        @Query("since") since: Long = 0,
        @Query("role") role: String = "mobile",
    ): Response<RelayWaitResponse>
}
