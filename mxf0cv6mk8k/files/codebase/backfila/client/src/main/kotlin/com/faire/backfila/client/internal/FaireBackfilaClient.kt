package com.faire.backfila.client.internal

import app.cash.backfila.client.BackfilaApi
import app.cash.backfila.client.OnStartup
import app.cash.backfila.client.internal.BackfilaClient
import app.cash.backfila.protos.service.CheckBackfillStatusRequest
import app.cash.backfila.protos.service.CheckBackfillStatusResponse
import app.cash.backfila.protos.service.ConfigureServiceRequest
import app.cash.backfila.protos.service.ConfigureServiceResponse
import app.cash.backfila.protos.service.CreateAndStartBackfillRequest
import app.cash.backfila.protos.service.CreateAndStartBackfillResponse
import com.faire.backfila.client.BackfilaApiModule
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.tracing.setError
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.OkHttpClient
import retrofit2.Call
import java.io.IOException
import java.io.UncheckedIOException

private val logger = Logger.getLogger(ProductArea.BACKFILA)

@Singleton
class FaireBackfilaClient @Inject internal constructor(
    private val backfilaApi: BackfilaApi,
    private val onStartup: OnStartup,
    private val tracer: Tracer,
) : BackfilaClient {
    override fun configureService(request: ConfigureServiceRequest): ConfigureServiceResponse {
        return executeCall(
            operation = "configureService",
            call = backfilaApi.configureService(request),
        )
    }

    override fun createAndStartBackfill(request: CreateAndStartBackfillRequest): CreateAndStartBackfillResponse {
        val backfillName = request.create_request?.backfill_name
        val dryRun = request.create_request?.dry_run
        return executeCall(
            operation = "createAndStartBackfill(backfillName=$backfillName, dryRun=$dryRun)",
            call = backfilaApi.createAndStartbackfill(request),
        )
    }

    override fun checkBackfillStatus(request: CheckBackfillStatusRequest): CheckBackfillStatusResponse {
        return executeCall(
            operation = "checkBackfillStatus(backfillRunId=${request.backfill_run_id})",
            call = backfilaApi.checkBackfillStatus(request),
        )
    }

    override val throwOnStartup: Boolean
        get() = onStartup == OnStartup.THROW_ON_STARTUP

    private fun <T : Any> executeCall(
        operation: String,
        call: Call<T>,
    ): T {
        try {
            val response = call.execute()
            if (!response.isSuccessful) {
                val errorBody = try {
                    response.errorBody()?.use { it.string() }?.takeIf { it.isNotBlank() }
                } catch (readException: IOException) {
                    logger.warn(readException, "Failed to read error body for Backfila $operation")
                    null
                }
                val detailSuffix = errorBody?.let { " - $it" }.orEmpty()
                throw IOException(
                    "Call failed for $operation: ${response.code()} ${response.message()}$detailSuffix",
                )
            }
            return response.body()
                ?: throw IOException("Empty response body for Backfila $operation")
        } catch (e: IOException) {
            logger.warn(e, "Backfila client call failed for $operation")
            tracer.activeSpan()?.setError(e)
            throw UncheckedIOException(e)
        }
    }

    companion object {
        fun create(
            baseUrl: String,
            okHttpClientBuilder: OkHttpClient.Builder,
            onStartup: OnStartup = OnStartup.CONTINUE_ON_STARTUP,
            tracer: Tracer,
        ): FaireBackfilaClient {
            val backfilaApi = BackfilaApiModule(baseUrl = baseUrl).provideBackfilaApi(okHttpClientBuilder)
            return FaireBackfilaClient(
                backfilaApi = backfilaApi,
                onStartup = onStartup,
                tracer = tracer,
            )
        }
    }
}
