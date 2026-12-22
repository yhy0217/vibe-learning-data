package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.retrofit.RetrofitResult
import com.faire.core.retrofit.safeExecute
import com.faire.core.retrofit.safeExecuteOrThrowBasedOnFailure
import com.faire.core.retrofit.safeExecuteWithWrappedFailure
import com.faire.core.retrofit.withStringFailure
import com.faire.settings.FulfillmentSetting.SHIPBOB_PARENT_CHANNEL_ID
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.service.FulfillmentCreateOrderRequest
import com.faire.shipping.fulfillment.service.FulfillmentCreateOrderResponse
import com.faire.shipping.fulfillment.service.FulfillmentCredentialContext
import com.faire.shipping.fulfillment.service.FulfillmentCredentialContext.BrandAccount
import com.faire.shipping.fulfillment.service.FulfillmentCredentialContext.ParentAccount
import com.faire.shipping.fulfillment.service.FulfillmentRequestSourceResolver
import com.faire.vendor.shipbob.ShipbobServiceApi
import com.faire.vendor.shipbob.models.ShipbobGetOrderResponse
import com.github.benmanes.caffeine.cache.Caffeine
import com.google.gson.JsonParseException
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.eclipse.jetty.http.HttpStatus
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.SHIPBOB)

/**
 * ShipBob returned an order we can't deserialize. Retrying gets the same body back, so callers should not retry it
 * in a tight loop; it needs a code fix or a change on ShipBob's side.
 */
internal class ShipbobUnreadableOrderException(
    val externalOrderId: String,
    cause: JsonParseException,
) : IllegalStateException("Couldn't read ShipBob order $externalOrderId: ${cause.message}", cause)

@Singleton
@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobOrderClient @Inject constructor(
    private val shipbobServiceApi: ShipbobServiceApi,
    @WithShipbobLongTimeout private val shipbobServiceApiWithLongTimeout: ShipbobServiceApi,
    private val shipbobAuthorizationResolver: ShipbobAuthorizationResolver,
    private val orderRequestConverter: ShipbobOrderRequestConverter,
    private val settings: Settings,
    private val env: Env,
    private val shipbobChannelResolver: ShipbobChannelResolver,
) {
    private val channelIdCache = Caffeine.newBuilder()
        .expireAfterWrite(Duration.ofHours(24))
        .maximumSize(10_000)
        .build<Token<BRAND>, String>()

    fun createOrder(
        credentialContext: FulfillmentCredentialContext,
        request: FulfillmentCreateOrderRequest,
    ): FulfillmentCreateOrderResponse {
        when (credentialContext) {
            is BrandAccount -> require(FulfillmentRequestSourceResolver.isBrandOrderReference(request.sourceOrderReferenceId)) {
                "sourceOrderReferenceId must be a valid brand order token, but was: ${request.sourceOrderReferenceId}"
            }
            is ParentAccount -> {
                shipbobAuthorizationResolver.requireSupportedParentAccount(credentialContext.account)
                require(FulfillmentRequestSourceResolver.isFulfillmentOrderReference(request.sourceOrderReferenceId)) {
                    "sourceOrderReferenceId must be a valid fulfillment order token, but was: ${request.sourceOrderReferenceId}"
                }
            }
        }
        val authorization = shipbobAuthorizationResolver.forCredentialContext(credentialContext)
        val channelId = channelIdFor(credentialContext, authorization)
        val shipbobRequest = orderRequestConverter.convert(request)

        if (!env.isProduction) {
            logger.info(
                message = "Creating ShipBob order in non-prod environment",
                metadata = mapOf("shipbobRequestBody" to shipbobRequest),
            )
        }

        val createResult = shipbobServiceApiWithLongTimeout.createOrder(
            authorization = authorization,
            channelId = channelId,
            request = shipbobRequest,
        ).safeExecute()

        if (createResult.isSuccess()) {
            return buildCreateOrderResponse(createResult.success!!.id)
        }

        if (ShipbobCreateOrderIdempotency.isExistingOrderReferenceIdError(createResult)) {
            logger.info(
                message = "ShipBob createOrder returned existing ReferenceId; fetching order by referenceId",
                metadata = createOrderLogMetadata(credentialContext, request, shipbobRequest.referenceId),
            )
            return buildCreateOrderResponse(
                ShipbobCreateOrderIdempotency.fetchExistingOrderIdByReferenceId(
                    shipbobServiceApi = shipbobServiceApi,
                    authorization = authorization,
                    channelId = channelId,
                    referenceId = shipbobRequest.referenceId,
                ),
            )
        }

        error(createResult)
    }

    fun findOrder(
        credentialContext: FulfillmentCredentialContext,
        externalOrderId: String,
    ): ShipbobGetOrderResponse? {
        val wrappedResult = shipbobServiceApi.getOrder(
            authorization = shipbobAuthorizationResolver.forCredentialContext(credentialContext),
            orderId = externalOrderId,
        ).safeExecuteWithWrappedFailure(logErrors = false)
        val parseFailure = (wrappedResult.failure as? RetrofitResult.WrappedError.ErrorThrowable)?.error
        if (parseFailure is JsonParseException) {
            throw ShipbobUnreadableOrderException(externalOrderId, parseFailure)
        }
        val result = wrappedResult.withStringFailure()
        if (result.response?.code() == HttpStatus.NOT_FOUND_404) {
            return null
        }
        return result.success ?: error(result)
    }

    fun listOrdersByReferenceIds(
        credentialContext: FulfillmentCredentialContext,
        referenceIds: List<String>,
    ): List<ShipbobGetOrderResponse> {
        val authorization = shipbobAuthorizationResolver.forCredentialContext(credentialContext)
        return shipbobServiceApi.listOrders(
            authorization = authorization,
            channelId = channelIdFor(credentialContext, authorization),
            referenceIds = referenceIds.joinToString(separator = ","),
        ).safeExecuteOrThrowBasedOnFailure { error(it) }
    }

    private fun createOrderLogMetadata(
        credentialContext: FulfillmentCredentialContext,
        request: FulfillmentCreateOrderRequest,
        referenceId: String,
    ): Map<String, String> {
        val contextMetadata = when (credentialContext) {
            is BrandAccount -> mapOf("brandToken" to credentialContext.brandToken.id)
            is ParentAccount -> mapOf("parentAccount" to credentialContext.account.name)
        }
        return contextMetadata + mapOf(
            "referenceId" to referenceId,
            "sourceOrderReferenceId" to request.sourceOrderReferenceId.orEmpty(),
        )
    }

    private fun channelIdFor(
        credentialContext: FulfillmentCredentialContext,
        authorization: String,
    ): String =
        when (credentialContext) {
            is BrandAccount -> channelIdCache.get(credentialContext.brandToken) {
                shipbobChannelResolver.fetchChannelId(authorization)
            }
            is ParentAccount -> settings.get(SHIPBOB_PARENT_CHANNEL_ID).toString()
        }

    private fun buildCreateOrderResponse(externalOrderId: Long): FulfillmentCreateOrderResponse {
        return FulfillmentCreateOrderResponse(
            externalOrderId = externalOrderId.toString(),
        )
    }
}
