package com.faire.backfila.client

import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.ResponseBody
import retrofit2.Call
import retrofit2.http.POST
import retrofit2.http.Path

internal interface BackfilaPauseApi {
    @POST("/internal/backfills/{id}/pause")
    fun pause(@Path("id") backfillId: Long): Call<ResponseBody>
}

/**
 * [BackfillPauser] that calls the Backfila service. Throws if Backfila does not respond with a success status.
 */
@Singleton
internal class RealBackfillPauser @Inject constructor(
    private val pauseApi: BackfilaPauseApi,
) : BackfillPauser {
    override fun pauseBackfill(backfillId: Long) {
        val response = pauseApi.pause(backfillId).execute()
        response.body()?.close()
        check(response.isSuccessful) {
            "Failed to pause backfill $backfillId: HTTP ${response.code()} ${response.errorBody()?.string()}"
        }
    }
}
