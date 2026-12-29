package com.shaurya.shopfront.data.net

import kotlinx.serialization.json.JsonObject
import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/** One method per route in docs/server-api.md. Base URL ends in /api/v1/. "key" routes take Idempotency-Key. */
interface Api {
    @GET("/healthz") suspend fun healthz(): Response<HealthDto>

    // auth / users
    @POST("auth/google") suspend fun signInGoogle(@Body body: GoogleSignInBody): Response<SessionDto>
    @POST("auth/logout") suspend fun logout(): Response<Unit>
    @GET("me") suspend fun me(): Response<UserDto>
    @GET("users") suspend fun users(): Response<UsersDto>
    @PATCH("users/{id}")
    suspend fun patchUser(@Path("id") id: String, @Header("Idempotency-Key") key: String, @Body body: JsonObject): Response<UserEnvelope>

    // catalogue
    @POST("categories")
    suspend fun createCategory(@Header("Idempotency-Key") key: String, @Body body: CreateCategoryBody): Response<CategoryDto>
    @PATCH("categories/{id}")
    suspend fun patchCategory(@Path("id") id: String, @Header("Idempotency-Key") key: String, @Body body: JsonObject): Response<CategoryDto>
    @POST("products")
    suspend fun createProduct(@Header("Idempotency-Key") key: String, @Body body: CreateProductBody): Response<ProductDto>
    @GET("products/{id}") suspend fun product(@Path("id") id: String): Response<ProductDto>
    @PATCH("products/{id}")
    suspend fun patchProduct(@Path("id") id: String, @Header("Idempotency-Key") key: String, @Body body: JsonObject): Response<ProductDto>
    @DELETE("products/{id}")
    suspend fun deleteProduct(@Path("id") id: String, @Header("Idempotency-Key") key: String): Response<Unit>
    @PUT("products/{id}/price")
    suspend fun setPrice(@Path("id") id: String, @Header("Idempotency-Key") key: String, @Body body: SetPriceBody): Response<ProductDto>
    @GET("products/{id}/price-history") suspend fun priceHistory(@Path("id") id: String): Response<List<PriceChangeDto>>

    // media / photos
    @PUT("media/{sha}")
    suspend fun putMedia(@Path("sha") sha: String, @Header("Idempotency-Key") key: String, @Body body: RequestBody): Response<MediaPutDto>
    @POST("products/{id}/photos")
    suspend fun createPhoto(@Path("id") productId: String, @Header("Idempotency-Key") key: String, @Body body: CreatePhotoBody): Response<PhotoDto>
    @PATCH("photos/{id}")
    suspend fun patchPhoto(@Path("id") id: String, @Header("Idempotency-Key") key: String, @Body body: JsonObject): Response<PhotoDto>
    @DELETE("photos/{id}")
    suspend fun deletePhoto(@Path("id") id: String, @Header("Idempotency-Key") key: String): Response<Unit>

    // feed
    @GET("changes") suspend fun changes(@Query("since") since: Long, @Query("limit") limit: Int = 500): Response<ChangesPage>

    // bulk price (admin)
    @POST("bulk-price/preview")
    suspend fun bulkPreview(@Header("Idempotency-Key") key: String, @Body body: BulkPriceBody): Response<List<BulkLineDto>>
    @POST("bulk-price/apply")
    suspend fun bulkApply(@Header("Idempotency-Key") key: String, @Body body: BulkPriceBody): Response<BulkApplyDto>
    @POST("bulk-price/{id}/undo")
    suspend fun bulkUndo(@Path("id") id: String, @Header("Idempotency-Key") key: String): Response<UndoDto>
    @GET("bulk-price/{id}/undo-preview") suspend fun bulkUndoPreview(@Path("id") id: String): Response<UndoDto>

    // pairing / devices
    @POST("devices/pairing-codes")
    suspend fun createPairingCode(@Header("Idempotency-Key") key: String, @Body body: PairingBody): Response<PairingCodeDto>
    @POST("devices/redeem") suspend fun redeem(@Body body: RedeemBody): Response<RedeemDto> // not idempotent, no key
    @GET("devices") suspend fun devices(): Response<List<DeviceDto>>
    @DELETE("devices/{id}")
    suspend fun revokeDevice(@Path("id") id: String, @Header("Idempotency-Key") key: String): Response<Unit>

    // taps / stats
    @POST("taps") suspend fun taps(@Header("Idempotency-Key") key: String, @Body body: TapsBody): Response<TapsAcceptedDto>
    @GET("stats/top-products") suspend fun topProducts(@Query("days") days: Int = 7): Response<List<TopProductDto>>

    // posters (admin)
    @GET("banners") suspend fun banners(): Response<List<BannerDto>>
    @POST("banners")
    suspend fun createBanner(@Header("Idempotency-Key") key: String, @Body body: CreateBannerBody): Response<BannerDto>
    @PATCH("banners/{id}")
    suspend fun patchBanner(@Path("id") id: String, @Header("Idempotency-Key") key: String, @Body body: JsonObject): Response<BannerDto>
    @DELETE("banners/{id}")
    suspend fun deleteBanner(@Path("id") id: String, @Header("Idempotency-Key") key: String): Response<Unit>

    // app release feed
    @GET("app/latest") suspend fun appLatest(): Response<AppLatestDto>
}
