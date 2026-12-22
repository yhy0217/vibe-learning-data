package com.faire.fulfillment.staging_simulation.admin

import com.faire.api.ApiException
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.conflict
import com.faire.api.ApiException.Companion.forbidden
import com.faire.api.ApiException.Companion.notFound
import com.faire.api.DoNotMarkAsUnused
import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.currencyOf
import com.faire.common.mapToSet
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.env.Env
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogRequest
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.UserSession
import com.faire.core.time.Clock
import com.faire.fulfillment.staging_simulation.StagingFulfillmentRequestQueries
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.UserRole
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentShipmentQueries
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService.ShippedFulfillmentProductIdentifier
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService.ShippedFulfillmentShipment
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreateLock
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreator
import com.faire.shipping.fulfillment.service.shipbob.ShipbobFulfillmentShipmentCreator.CreateResult
import com.faire.shipping.proto.FulfillmentItem
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import com.faire.shipping.proto.FulfillmentRequest.PushStatus
import com.faire.shipping.proto.FulfillmentShipmentStatus
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.shipping.proto.SimulateFulfillmentRequestPushedRequest
import com.faire.shipping.proto.SimulateFulfillmentShipmentDeliveredRequest
import com.faire.shipping.proto.SimulateFulfillmentShipmentShippedRequest
import com.faire.shipping.proto.SimulatedFulfillmentShipmentsResponse
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.Post
import misk.web.QueryParam
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.eclipse.jetty.http.HttpStatus
import org.joda.money.CurrencyUnit
import java.util.UUID

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

private const val SIMULATE_SHIPMENT_PATH = "/api/v3/shipping/admin/fulfillment/simulate-shipment"
private const val DEFAULT_CARRIER = "USPS"
private const val DEFAULT_FULFILLMENT_COST_CENTS = 10_00L
private const val SIMULATED_EXTERNAL_SHIPMENT_ID_PREFIX = "sim-"
private const val SIMULATED_TRACKING_NUMBER_PREFIX = "SIM"
private const val SIMULATED_TRACKING_NUMBER_RANDOM_LENGTH = 20
private val PUSHABLE_STATUSES = setOf(PushStatus.NOT_PUSHED, PushStatus.PENDING)

/**
 * Non-production admin tool that records Fulfilled by Faire requests as if ShipBob had accepted, shipped, or delivered
 * them, writing through the same entities, shipment creator, and services as the ShipBob push job and webhooks without
 * calling ShipBob.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class SimulateFulfillmentShipmentAdminAction @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val fulfillmentShipmentEventsService: FulfillmentShipmentEventsService,
    private val shipbobFulfillmentShipmentCreator: ShipbobFulfillmentShipmentCreator,
    private val jobLocker: JobLocker,
    private val clock: Clock,
    private val env: Env,
) : WebAction {

    @Get(SIMULATE_SHIPMENT_PATH)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_VIEW_BRAND_INTEGRATIONS])
    @EndpointPriority(Priority.LOW)
    @DoNotMarkAsUnused(DoNotMarkAsUnused.Reason.STAGING_ONLY)
    fun listShipments(
        @QueryParam("fulfillment_order_token") fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
    ): SimulatedFulfillmentShipmentsResponse {
        requireNotProduction()
        return loadFulfillmentOrder(fulfillmentOrderToken)
    }

    @Post("$SIMULATE_SHIPMENT_PATH/pushed")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_ORDER_SHIPMENTS])
    @EndpointPriority(Priority.LOW)
    @EnableInputValidation
    @DoNotMarkAsUnused(DoNotMarkAsUnused.Reason.STAGING_ONLY)
    @LogRequest
    fun simulatePushed(
        @RequestBody request: SimulateFulfillmentRequestPushedRequest,
    ): SimulatedFulfillmentShipmentsResponse {
        requireNotProduction()
        val fulfillmentRequestToken = requireRequestNotNull(request.fulfillmentRequestToken) {
            "fulfillmentRequestToken is required"
        }.toToken<FULFILLMENT_REQUEST>()
        val fulfillmentOrderToken = resolveFulfillmentOrderToken(fulfillmentRequestToken)

        transactor.callPrimary { session ->
            val dbFulfillmentRequest = FulfillmentRequestQueries.findByTokenForUpdate(
                session,
                fulfillmentRequestToken,
            )
            requireRequest(dbFulfillmentRequest.pushStatus in PUSHABLE_STATUSES) {
                "Fulfillment request ${fulfillmentRequestToken.id} cannot be pushed " +
                    "(pushStatus: ${dbFulfillmentRequest.pushStatus})"
            }
            dbFulfillmentRequest.markOrderPushed(
                externalOrderId = "$SIMULATED_EXTERNAL_ORDER_ID_PREFIX${UUID.randomUUID()}",
                pushedAt = clock.currentDateTime(),
            )
            session.save(dbFulfillmentRequest)
        }

        return loadFulfillmentOrder(fulfillmentOrderToken)
    }

    @Post("$SIMULATE_SHIPMENT_PATH/shipped")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_ORDER_SHIPMENTS])
    @EndpointPriority(Priority.LOW)
    @EnableInputValidation
    @DoNotMarkAsUnused(DoNotMarkAsUnused.Reason.STAGING_ONLY)
    @LogRequest
    fun simulateShipped(
        @RequestBody request: SimulateFulfillmentShipmentShippedRequest,
    ): SimulatedFulfillmentShipmentsResponse {
        requireNotProduction()
        val fulfillmentRequestToken = requireRequestNotNull(request.fulfillmentRequestToken) {
            "fulfillmentRequestToken is required"
        }.toToken<FULFILLMENT_REQUEST>()
        val shippedProducts = request.fulfillmentRequestItems.map { toShippedProduct(it) }
        val distinctProductCount = shippedProducts.mapToSet { it.productOptionToken to it.itemType }.size
        requireRequest(distinctProductCount == shippedProducts.size) {
            "Each productOptionToken and itemType may only appear once"
        }
        val shipment = ShippedFulfillmentShipment(
            externalShipmentId = request.externalShipmentId.trimToNull()
                ?: "$SIMULATED_EXTERNAL_SHIPMENT_ID_PREFIX${UUID.randomUUID()}",
            trackingNumber = request.trackingNumber.trimToNull() ?: generateTrackingNumber(),
            carrier = request.carrier.trimToNull() ?: DEFAULT_CARRIER,
            fulfillmentPrice = toFulfillmentPrice(request.fulfillmentCost),
            shippedFulfillmentProductIdentifiers = shippedProducts,
        )
        val fulfillmentOrderToken = resolveFulfillmentOrderToken(fulfillmentRequestToken)
        val jobRun = jobLocker.getLockAndDoWork(
            lockName = ShipbobFulfillmentShipmentCreateLock.lockName(fulfillmentRequestToken),
            handleNotAcquired = { throw shipmentCreateInProgress(fulfillmentRequestToken) },
        ) {
            requireRequest(!shipmentExists(shipment.externalShipmentId)) {
                "A ShipBob shipment with externalShipmentId ${shipment.externalShipmentId} already exists"
            }
            requireItemsMatchFulfillmentRequest(
                fulfillmentRequestToken = fulfillmentRequestToken,
                shippedProducts = shippedProducts,
            )
            createShipment(fulfillmentOrderToken, fulfillmentRequestToken, shipment)
            requireRequest(shipmentExists(shipment.externalShipmentId)) {
                "Backend skipped shipment ${shipment.externalShipmentId}, " +
                    "e.g. because its tracking number is already in use"
            }
            JobRun.done()
        }
        if (!jobRun.succeeded) throw shipmentCreateInProgress(fulfillmentRequestToken)

        return loadFulfillmentOrder(fulfillmentOrderToken)
    }

    @Post("$SIMULATE_SHIPMENT_PATH/delivered")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN])
    @RequiredCapabilities([CapabilityEnum.ADMIN_EDIT_ORDER_SHIPMENTS])
    @EndpointPriority(Priority.LOW)
    @EnableInputValidation
    @DoNotMarkAsUnused(DoNotMarkAsUnused.Reason.STAGING_ONLY)
    @LogRequest
    fun simulateDelivered(
        @RequestBody request: SimulateFulfillmentShipmentDeliveredRequest,
    ): SimulatedFulfillmentShipmentsResponse {
        requireNotProduction()
        val fulfillmentRequestToken = requireRequestNotNull(request.fulfillmentRequestToken) {
            "fulfillmentRequestToken is required"
        }.toToken<FULFILLMENT_REQUEST>()
        val externalShipmentId = requireRequestNotNull(request.externalShipmentId.trimToNull()) {
            "externalShipmentId is required"
        }
        val now = clock.currentDateTime()
        val deliveredAt = request.deliveredAt?.toDateTime() ?: now
        requireRequest(!deliveredAt.isAfter(now)) { "deliveredAt must not be in the future" }
        val fulfillmentOrderToken = resolveFulfillmentOrderToken(fulfillmentRequestToken)

        val fulfillmentShipmentToken = transactor.callPrimaryReadOnly { session ->
            val dbFulfillmentShipment = FulfillmentShipmentQueries.singleOrNullByVendorAndExternalShipmentId(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                externalShipmentId = externalShipmentId,
            )?.takeIf { it.isLinked } ?: throw notFound(message = "ShipBob shipment not found: $externalShipmentId")
            requireRequest(dbFulfillmentShipment.fulfillmentRequestToken == fulfillmentRequestToken) {
                "Shipment $externalShipmentId does not belong to fulfillment request ${fulfillmentRequestToken.id}"
            }
            requireRequest(dbFulfillmentShipment.fulfillmentShipmentStatus != FulfillmentShipmentStatus.DELIVERED) {
                "Shipment $externalShipmentId is already delivered"
            }
            dbFulfillmentShipment.token
        }
        fulfillmentShipmentEventsService.advanceToDelivered(fulfillmentShipmentToken, deliveredAt)

        return loadFulfillmentOrder(fulfillmentOrderToken)
    }

    private fun requireNotProduction() {
        if (env.isProduction) {
            throw forbidden("This endpoint is not available in production")
        }
    }

    private fun resolveFulfillmentOrderToken(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
    ): Token<FULFILLMENT_ORDER> {
        return transactor.callPrimaryReadOnly { session ->
            FulfillmentRequestQueries.findByTokenOrNull(session, fulfillmentRequestToken)?.fulfillmentOrderToken
        } ?: throw notFound(
            entityToken = fulfillmentRequestToken,
            message = "Fulfillment request not found: ${fulfillmentRequestToken.id}",
        )
    }

    /** The shipment creator writes unmatched items as an empty shipment and does not cap quantities. */
    private fun requireItemsMatchFulfillmentRequest(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        shippedProducts: List<ShippedFulfillmentProductIdentifier>,
    ) {
        val unmatchedProducts = transactor.callPrimaryReadOnly { session ->
            val shippedQuantityByRequestItemToken = FulfillmentShipmentQueries
                .findByFulfillmentRequestToken(session, fulfillmentRequestToken)
                .flatMap { it.getFulfillmentShipmentItems() }
                .groupBy { it.fulfillmentRequestItemToken }
                .mapValues { (_, dbFulfillmentShipmentItems) -> dbFulfillmentShipmentItems.sumOf { it.quantity } }
            val unshippedQuantityByItemKey = FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken)
                .getFulfillmentRequestItems()
                .associate { dbFulfillmentRequestItem ->
                    val shippedQuantity = shippedQuantityByRequestItemToken[dbFulfillmentRequestItem.token] ?: 0L
                    val itemKey = dbFulfillmentRequestItem.fulfillmentProductVendorMatchToken to
                        dbFulfillmentRequestItem.itemType
                    itemKey to dbFulfillmentRequestItem.fulfillmentQuantity - shippedQuantity
                }
            val vendorMatchTokenByProductOptionToken = FulfillmentProductVendorMatchesQueries
                .findTokensByProductOptionTokensAndVendor(
                    session = session,
                    productOptionTokens = shippedProducts.mapNotNull { it.productOptionToken },
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                )
            shippedProducts.filter { shippedProduct ->
                val vendorMatchToken = shippedProduct.productOptionToken?.let { vendorMatchTokenByProductOptionToken[it] }
                val unshippedQuantity = vendorMatchToken?.let {
                    unshippedQuantityByItemKey[it to shippedProduct.itemType]
                }
                unshippedQuantity == null || shippedProduct.quantity > unshippedQuantity
            }
        }
        requireRequest(unmatchedProducts.isEmpty()) {
            val unmatchedItems = unmatchedProducts.joinToString {
                "${it.productOptionToken?.id} (${it.itemType}, quantity ${it.quantity})"
            }
            "Items are not on fulfillment request ${fulfillmentRequestToken.id} or exceed its unshipped quantity: $unmatchedItems"
        }
    }

    private fun createShipment(
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        shipment: ShippedFulfillmentShipment,
    ) {
        val result = try {
            shipbobFulfillmentShipmentCreator.createRemainingShipments(
                fulfillmentRequestToken = fulfillmentRequestToken,
                fulfillmentOrderToken = fulfillmentOrderToken,
                shipmentsToCreate = listOf(shipment),
            )
        } catch (e: ApiException) {
            if (e.statusCode != HttpStatus.BAD_REQUEST_400) throw e

            logger.warn(
                throwable = e,
                message = "Backend rejected the simulated FBF shipment",
                metadata = CustomLogDetails.metadata(
                    "fulfillmentOrderToken" to fulfillmentOrderToken.id,
                    "fulfillmentRequestToken" to fulfillmentRequestToken.id,
                    "externalShipmentId" to shipment.externalShipmentId,
                ),
            )
            val reason = e.message ?: "no reason given"
            throw badRequest("Backend rejected the simulated shipment: $reason")
        }
        when (result) {
            is CreateResult.Created -> Unit
            is CreateResult.Skipped -> throw badRequest(result.reason)
        }
    }

    private fun shipmentCreateInProgress(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>): ApiException {
        return conflict(
            "Another ShipBob shipment is being created for fulfillment request ${fulfillmentRequestToken.id}, " +
                "try again shortly",
        )
    }

    private fun shipmentExists(externalShipmentId: String): Boolean {
        return fulfillmentShipmentEventsService.findShipmentTokenByVendorAndExternalShipmentId(
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            externalShipmentId = externalShipmentId,
        ) != null
    }

    private fun loadFulfillmentOrder(
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
    ): SimulatedFulfillmentShipmentsResponse {
        return transactor.callPrimaryReadOnly { session ->
            val dbFulfillmentRequests = listOfNotNull(
                StagingFulfillmentRequestQueries.singleOrNullByFulfillmentOrderToken(
                    session,
                    fulfillmentOrderToken,
                ),
            )
            val dbFulfillmentShipments = dbFulfillmentRequests.flatMap { dbFulfillmentRequest ->
                FulfillmentShipmentQueries
                    .findByFulfillmentRequestToken(session, dbFulfillmentRequest.token)
                    .sortedBy { it.createdAt }
            }
            val vendorMatchTokens = dbFulfillmentRequests
                .flatMap { it.getFulfillmentRequestItems() }
                .mapToSet { it.fulfillmentProductVendorMatchToken }
            SimulatedFulfillmentShipmentsResponse(
                fulfillmentOrderToken = fulfillmentOrderToken.id,
                fulfillmentRequests = dbFulfillmentRequests.map { wireAdapter.toWire(it) },
                fulfillmentShipments = dbFulfillmentShipments.map { wireAdapter.toWire(it) },
                fulfillmentProductVendorMatches = FulfillmentProductVendorMatchesQueries
                    .findByTokens(session, vendorMatchTokens)
                    .map { wireAdapter.toWire(it) },
            )
        }
    }

    private fun toFulfillmentPrice(fulfillmentCost: FaireMoney?): FaireMoney {
        if (fulfillmentCost == null) return moneyOf(DEFAULT_FULFILLMENT_COST_CENTS, CurrencyUnit.USD)

        val amountCents = requireRequestNotNull(fulfillmentCost.amountCents) { "fulfillmentCost.amountCents is required" }
        requireRequest(amountCents >= 0) { "fulfillmentCost must not be negative" }
        val currency = requireRequestNotNull(currencyOf(fulfillmentCost.currency)) {
            "fulfillmentCost.currency is not a valid currency: ${fulfillmentCost.currency}"
        }
        return moneyOf(amountCents, currency)
    }

    private fun toShippedProduct(item: FulfillmentItem): ShippedFulfillmentProductIdentifier {
        val productOptionToken = requireRequestNotNull(item.productOptionToken) { "productOptionToken is required" }
        val quantity = requireRequestNotNull(item.quantity) { "quantity is required" }
        requireRequest(quantity > 0) { "quantity must be positive" }
        val itemType = requireRequestNotNull(
            item.itemType?.takeIf { it != FulfillmentRequestItemType.FULFILLMENT_REQUEST_ITEM_TYPE_UNKNOWN },
        ) { "itemType is required" }
        return ShippedFulfillmentProductIdentifier(
            productOptionToken = productOptionToken.toToken(),
            quantity = quantity,
            itemType = itemType,
        )
    }

    private fun generateTrackingNumber(): String {
        val randomSuffix = UUID.randomUUID().toString().replace("-", "").take(SIMULATED_TRACKING_NUMBER_RANDOM_LENGTH)
        return "$SIMULATED_TRACKING_NUMBER_PREFIX${randomSuffix.uppercase()}"
    }

    companion object {
        internal const val SIMULATED_EXTERNAL_ORDER_ID_PREFIX = "sim-order-"
    }
}

private fun String?.trimToNull(): String? = this?.trim()?.ifEmpty { null }
