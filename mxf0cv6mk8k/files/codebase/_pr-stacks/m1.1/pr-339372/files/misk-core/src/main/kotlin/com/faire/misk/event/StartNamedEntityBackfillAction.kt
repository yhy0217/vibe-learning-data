package com.faire.misk.event

import app.cash.backfila.client.BackfilaManagementClient
import com.faire.api.ApiException
import com.faire.backfila.client.createAndStartBackfill
import com.faire.core.event.EventBackfillStartNamedEntityBackfillBlockingServer
import com.faire.core.event.NamedEventBackfillFilter
import com.faire.core.event.NamedEventBackfillFilterParamsDecoder
import com.faire.core.event.StartNamedEntityBackfillRequest
import com.faire.core.event.StartNamedEntityBackfillResponse
import com.faire.core.event.TokenNamedPublishableEntityBackfill
import com.faire.core.event.TokenNamedPublishableEntityBackfillParameters
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.AnyServiceAccess
import com.faire.validation.annotations.EnableInputValidation
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.MiskCaller
import misk.scope.ActionScoped
import misk.web.actions.WebAction

/**
 * Starts a [TokenNamedPublishableEntityBackfill] for a registered [NamedEventBackfillFilter], targeting the
 * authenticated calling service resolved from [MiskCaller].
 */
@Singleton
@TagProductArea(ProductArea.EVENTS)
internal class StartNamedEntityBackfillAction @Inject constructor(
    private val miskCaller: ActionScoped<MiskCaller?>,
    private val filtersByName: Map<String, @JvmSuppressWildcards NamedEventBackfillFilter<*, *, *>>,
    private val filterParamsDecoder: NamedEventBackfillFilterParamsDecoder,
    private val backfilaManagementClient: BackfilaManagementClient,
) : WebAction, EventBackfillStartNamedEntityBackfillBlockingServer {
    @AnyServiceAccess
    @LogRequest
    @EnableInputValidation
    override fun StartNamedEntityBackfill(
        request: StartNamedEntityBackfillRequest,
    ): StartNamedEntityBackfillResponse {
        val callerService = miskCaller.get()?.service
            ?.removeSuffix("-web")
            ?.removeSuffix("-worker")
            ?.takeIf { it.isNotBlank() }
            ?: throw ApiException.forbidden("no calling service provided")

        val filterName = request.filterName?.takeIf { it.isNotBlank() }
            ?: throw ApiException.badRequest(message = "filterName is required", fieldName = "filterName")

        val filter = filtersByName[filterName]
            ?: throw ApiException.badRequest(
                message = "Unknown named event backfill filter: $filterName",
                fieldName = "filterName",
            )

        val filterParamsJson = request.filterParamsJson.orEmpty()
        validateFilterParams(filter, filterParamsJson)

        val backfillRunId = backfilaManagementClient.createAndStartBackfill<TokenNamedPublishableEntityBackfill>(
            dryRun = false,
            batchSize = filter.batchSize,
            numThreads = filter.numThreads,
            extraSleepMs = filter.extraSleepMs,
            parameters = TokenNamedPublishableEntityBackfillParameters(
                filterName = filterName,
                filterParamsJson = filterParamsJson,
                targetServiceName = callerService,
                excludedConsumerNames = request.excludedConsumerNames.takeIf { it.isNotEmpty() }?.joinToString(","),
            ),
        )

        return StartNamedEntityBackfillResponse(backfillRunId = backfillRunId)
    }

    private fun <M : Message<M, *>> validateFilterParams(
        filter: NamedEventBackfillFilter<*, *, M>,
        filterParamsJson: String,
    ) {
        filterParamsDecoder.decodeAndValidate(filter, filterParamsJson)
    }
}
