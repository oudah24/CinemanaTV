package com.cinematv.app.data.api

import com.cinematv.app.data.model.*
import okhttp3.ResponseBody
import retrofit2.http.*

/** Endpoints recovered from the official Cinemana Android app (ApiServices.kt). */
interface CinemanaApi {
    @GET("banner/level/{level}")
    suspend fun banner(@Path("level") level: String): List<Video>

    @GET("videoGroups/lang/{lang}/level/{level}")
    suspend fun homeGroups(@Path("lang") lang: String, @Path("level") level: String): HomeGroups

    @GET("videoListPagination")
    suspend fun groupPage(
        @Query("groupID") groupId: String,
        @Query("level") level: String,
        @Query("itemsPerPage") itemsPerPage: String,
        @Query("page") page: Int,
    ): List<Video>

    @GET("video/V/2")
    suspend fun browse(
        @Query("categoryNb") categoryNb: String,
        @Query("videoKind") videoKind: String,
        @Query("langNb") langNb: String,
        @Query("itemsPerPage") itemsPerPage: String,
        @Query("pageNumber") pageNumber: String,
        @Query("level") level: String,
        @Query("sortParam") sortParam: String,
    ): List<Video>

    /** Actor / director page (by id, so results are exact). */
    @GET("staff/actorID/{actorId}/level/{level}")
    suspend fun staff(@Path("actorId") actorId: String, @Path("level") level: String): StaffPage

    /** Shabakaty's recommendation service ("More like this" in the official app). */
    @POST
    suspend fun recommendations(@Url url: String, @Body body: RecommendationsRequest): RecommendationsResponse

    @GET("getCollection/collectionID/{id}/level/{level}")
    suspend fun collection(@Path("id") id: String, @Path("level") level: String): List<CollectionItem>

    /** Home's "Recently added" in the official app. */
    @GET("newlyVideosItems/level/{level}/offset/12/")
    suspend fun recentlyAdded(@Path("level") level: String): List<Video>

    /** Home's "Franchises" in the official app: every collection, each with its titles. */
    @GET("collectionsId/level/{level}")
    suspend fun collections(@Path("level") level: String): List<CollectionItem>

    @GET("categories")
    suspend fun categories(): List<Category>

    /** Same call as the official app: type = "movies" | "series", year = "1900,<this year>", page from 0. */
    @GET("AdvancedSearch")
    suspend fun search(
        @Query("videoTitle") videoTitle: String?,
        @Query("staffTitle") staffTitle: String?,
        @Query("type") type: String,
        @Query(value = "year", encoded = true) year: String,
        @Query("page") page: Int,
        @Query("level") level: String,
        @Query("category_id") category: String? = null,
    ): List<Video>

    /** Title search used by the community TV app; merged in as a fallback. */
    @GET("video/V/2/videoKind/{kind}/categoryNb/0/langNb/0/sortParam/desc/itemsPerPage/30/video_title_search/{q}")
    suspend fun titleSearch(@Path("kind") kind: String, @Path("q") query: String): List<Video>

    @GET("allVideoInfo/id/{id}")
    suspend fun videoInfo(@Path("id") id: String): Video

    @GET("videoSeason/id/{rootId}")
    suspend fun seasons(@Path("rootId") rootId: String): List<Video>

    @GET("transcoddedFiles/id/{id}")
    suspend fun transcodedFiles(@Path("id") id: String): List<TranscodedFile>

    @FormUrlEncoded
    @POST("history/")
    suspend fun userList(
        @Field("pageNumber") pageNumber: String,
        @Field("user_id") userId: String,
        @Field("kind") kind: String,
    ): UserList

    /**
     * The episodes of one show this account has watched (ids), as the official app marks them on the
     * show page ("highlightEpisode"): exact, whatever copy was played and however old the history is.
     */
    @FormUrlEncoded
    @POST("highlightEpisode/")
    suspend fun watchedEpisodes(@Field("videoID") rootId: String): List<String>

    /** Series this account subscribed to (the official app announces their new episodes). */
    @POST("get_subscriptions")
    suspend fun subscriptions(): List<Video>

    @FormUrlEncoded
    @POST("add_subscriptions/")
    suspend fun subscribe(@Field("user_id") userId: String, @Field("video_id") videoId: String): ResponseBody

    @FormUrlEncoded
    @POST("remove_subscriptions/")
    suspend fun unsubscribe(@Field("user_id") userId: String, @Field("video_id") videoId: String): ResponseBody

    @FormUrlEncoded
    @POST("addToHistory/")
    suspend fun addToList(
        @Field("user_id") userId: String,
        @Field("videoId") videoId: String,
        @Field("kind") kind: String,
    ): ResponseBody

    @FormUrlEncoded
    @POST("removeFromHistory/")
    suspend fun removeFromList(
        @Field("user_id") userId: String,
        @Field("videoId") videoId: String,
        @Field("kind") kind: String,
    ): ResponseBody

    @FormUrlEncoded
    @POST("login/")
    suspend fun registerDevice(
        @Field("deviceId") deviceId: String,
        @Field("deviceName") deviceName: String,
        @Field("playerId") playerId: String,
    ): ResponseBody

    @FormUrlEncoded
    @POST("logout/")
    suspend fun unregisterDevice(@Field("deviceId") deviceId: String): ResponseBody
}

/** Shabakaty identity server (IdentityServer / OpenID Connect). */
interface AccountApi {
    @FormUrlEncoded
    @POST("core/connect/token")
    suspend fun passwordToken(
        @Header("Authorization") basic: String,
        @Field("username") username: String,
        @Field("password") password: String,
        @Field("scope") scope: String,
        @Field("grant_type") grantType: String = "password",
    ): retrofit2.Response<TokenResponse>

    @FormUrlEncoded
    @POST("core/connect/token")
    suspend fun refreshToken(
        @Header("Authorization") basic: String,
        @Field("refresh_token") refreshToken: String,
        @Field("scope") scope: String?,          // null = left out (the scope granted at sign-in)
        @Field("grant_type") grantType: String = "refresh_token",
    ): retrofit2.Response<TokenResponse>

    @GET("core/connect/userinfo")
    suspend fun userInfo(@Header("Authorization") bearer: String): UserInfo
}
