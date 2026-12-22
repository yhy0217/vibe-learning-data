package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.FULFILLMENT_REQUEST_ITEM
import com.faire.common.TokenType.FULFILLMENT_SHIPMENT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.mapNotNullToSet
import com.faire.core.env.Env
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.fulfillment.client.BackendShipmentFulfillmentClient
import com.faire.fulfillment.proto.ShipmentDataForFulfillment
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.ShipmentState
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentShipment
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentShipmentItem
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentShipmentQueries
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService.ShippedFulfillmentProductIdentifier
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService.ShippedFulfillmentShipment
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import com.faire.shipping.proto.FulfillmentShipmentStatus
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

private data class FulfillmentShipmentContext(
    val fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
    val requestItemTokensByVendorMatchAndItemType: Map<
        Pair<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, FulfillmentRequestItemType>,
        List<Token<FULFILLMENT_REQUEST_ITEM>>,
        >,
    val productOptionTokensToVendorMatchTokens: Map<Token<PRODUCT_OPTION>, Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>>,
    val prepackRecipesByVendorMatchToken: Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, PrepackRecipe>,
    val existingShipmentTokens: Set<Token<SHIPMENT>>,
    val isBatchedOrder: Boolean,
)

@Singleton
internal class RealFulfillmentShipmentEventsService @Inject constructor(
    private val env: Env,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val dbFulfillmentShipmentFactory: DbFulfillmentShipment.Factory,
    private val dbFulfillmentShipmentItemFactory: DbFulfillmentShipmentItem.Factory,
    private val backendShipmentFulfillmentClient: BackendShipmentFulfillmentClient,
) : FulfillmentShipmentEventsService {

    override fun createFulfillmentShipmentAndLinkRelatedEntities(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        fulfillmentVendor: FulfillmentVendor,
        shipment: ShippedFulfillmentShipment,
    ): Token<FULFILLMENT_SHIPMENT> {
        var existingShipmentToken: Token<FULFILLMENT_SHIPMENT>? = null

        // Read-only context load on the caller's fulfillment-order-routed scope; the cross-config
        // vendor-match read rides it via bidirectional replication. Keep this transaction read-only.
        val fulfillmentShipmentContext = transactor.callPrimaryReadOnly { session ->
            val existingDbFulfillmentShipment = findExistingFulfillmentShipment(
                session = session,
                fulfillmentRequestToken = fulfillmentRequestToken,
                fulfillmentVendor = fulfillmentVendor,
                externalShipmentId = shipment.externalShipmentId,
            )
            if (existingDbFulfillmentShipment?.isLinked == true) {
                logger.warn {
                    "Create fulfillment shipment called but shipment already exists for vendor " +
                        "$fulfillmentVendor and externalShipmentId ${shipment.externalShipmentId}. " +
                        "Returning existing shipment token."
                }
                existingShipmentToken = existingDbFulfillmentShipment.token
                return@callPrimaryReadOnly null
            }

            val dbFulfillmentRequest = FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken)
            val requestItemTokensByVendorMatchAndItemType = dbFulfillmentRequest.getFulfillmentRequestItems()
                .groupBy(
                    keySelector = { Pair(it.fulfillmentProductVendorMatchToken, it.itemType) },
                    valueTransform = { it.token },
                )
            val productOptionTokens = shipment.shippedFulfillmentProductIdentifiers.mapNotNull { it.productOptionToken }
            val productOptionTokensToVendorMatchTokens = FulfillmentProductVendorMatchesQueries
                .findTokensByProductOptionTokensAndVendor(session, productOptionTokens, fulfillmentVendor)
            val prepackRecipesByVendorMatchToken = findPrepackRecipesByVendorMatchToken(
                session = session,
                fulfillmentVendor = fulfillmentVendor,
                vendorMatchTokens = shipment.prepackVendorMatchTokens(),
            )
            val existingShipmentTokens = FulfillmentShipmentQueries
                .findByFulfillmentRequestToken(session, fulfillmentRequestToken)
                .mapNotNullToSet { it.shipmentToken }
            FulfillmentShipmentContext(
                fulfillmentOrderToken = dbFulfillmentRequest.fulfillmentOrderToken,
                requestItemTokensByVendorMatchAndItemType = requestItemTokensByVendorMatchAndItemType,
                productOptionTokensToVendorMatchTokens = productOptionTokensToVendorMatchTokens,
                prepackRecipesByVendorMatchToken = prepackRecipesByVendorMatchToken,
                existingShipmentTokens = existingShipmentTokens,
                isBatchedOrder = FulfillmentRequestSourceResolver.isFulfillmentOrderReference(dbFulfillmentRequest.sourceOrderReferenceId),
            )
        }

        if (existingShipmentToken != null) return existingShipmentToken
        checkNotNull(fulfillmentShipmentContext)

        val allShipmentTokens = backendShipmentFulfillmentClient.createShipmentsForFulfillment(
            fulfillmentOrderToken = fulfillmentShipmentContext.fulfillmentOrderToken,
            shipmentsForFulfillment = listOf(
                shipment.toShipmentDataForFulfillment(fulfillmentShipmentContext.prepackRecipesByVendorMatchToken),
            ),
        )

        val newShipmentTokens = allShipmentTokens.filter { it !in fulfillmentShipmentContext.existingShipmentTokens }
        val shipmentToken = if (fulfillmentShipmentContext.isBatchedOrder) {
            newShipmentTokens.firstOrNull()
                ?: throw IllegalStateException(
                    "Expected at least one new shipment token but found none for fulfillment request: " +
                        fulfillmentRequestToken,
                )
        } else {
            newShipmentTokens.singleOrNull()
                ?: throw IllegalStateException(
                    "Expected exactly one new shipment token but found ${newShipmentTokens.size} " +
                        "for fulfillment request: $fulfillmentRequestToken",
                )
        }

        return transactor.callPrimary { session ->
            val existingDbFulfillmentShipment = findExistingFulfillmentShipment(
                session = session,
                fulfillmentRequestToken = fulfillmentRequestToken,
                fulfillmentVendor = fulfillmentVendor,
                externalShipmentId = shipment.externalShipmentId,
            )
            if (existingDbFulfillmentShipment?.isLinked == true) {
                logger.warn {
                    "Create fulfillment shipment called but shipment already exists for vendor " +
                        "$fulfillmentVendor and externalShipmentId ${shipment.externalShipmentId}. " +
                        "Returning existing shipment token."
                }
                return@callPrimary existingDbFulfillmentShipment.token
            }

            val dbFulfillmentShipment = if (existingDbFulfillmentShipment != null) {
                existingDbFulfillmentShipment.linkShipment(
                    shipmentToken = shipmentToken,
                    trackingCode = shipment.trackingNumber,
                    carrier = shipment.carrier,
                    fulfillmentCost = shipment.fulfillmentPrice,
                )
                session.update(existingDbFulfillmentShipment)
                existingDbFulfillmentShipment
            } else {
                dbFulfillmentShipmentFactory.create(
                    session = session,
                    fulfillmentRequestToken = fulfillmentRequestToken,
                    shipmentToken = shipmentToken,
                    fulfillmentVendor = fulfillmentVendor,
                    externalShipmentId = shipment.externalShipmentId,
                    trackingCode = shipment.trackingNumber,
                    carrier = shipment.carrier,
                    fulfillmentShipmentStatus = FulfillmentShipmentStatus.AWAITING_CARRIER_PICKUP,
                    fulfillmentCost = shipment.fulfillmentPrice,
                )
            }

            for (shippedProduct in shipment.shippedFulfillmentProductIdentifiers) {
                val vendorMatchToken = shippedProduct.resolveVendorMatchToken(
                    fulfillmentShipmentContext.productOptionTokensToVendorMatchTokens,
                )
                if (vendorMatchToken == null) {
                    logger.error(
                        message = "Skipping shipped product with no vendor match. " +
                            "This product may have been added externally (e.g. promo pack in ShipBob).",
                        metadata = mapOf(
                            "productOptionToken" to shippedProduct.productOptionToken?.id.orEmpty(),
                            "fulfillmentRequestToken" to fulfillmentRequestToken.id,
                        ),
                    )
                    continue
                }

                val requestItemTokens =
                    fulfillmentShipmentContext.requestItemTokensByVendorMatchAndItemType[Pair(vendorMatchToken, shippedProduct.itemType)]
                if (requestItemTokens == null) {
                    logger.error(
                        message = "Skipping shipped product with no matching fulfillment request item. " +
                            "This product may have been added externally (e.g. promo pack in ShipBob).",
                        metadata = mapOf(
                            "productOptionToken" to shippedProduct.productOptionToken?.id.orEmpty(),
                            "vendorMatchToken" to vendorMatchToken.id,
                            "itemType" to shippedProduct.itemType.name,
                            "fulfillmentRequestToken" to fulfillmentRequestToken.id,
                        ),
                    )
                    continue
                }

                for (requestItemToken in requestItemTokens) {
                    dbFulfillmentShipmentItemFactory.create(
                        session = session,
                        fulfillmentShipmentToken = dbFulfillmentShipment.token,
                        fulfillmentRequestItemToken = requestItemToken,
                        quantity = shippedProduct.quantity,
                    )
                }
            }

            dbFulfillmentShipment.token
        }
    }

    override fun createBackendShipments(
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        fulfillmentVendor: FulfillmentVendor,
        fulfillmentShipments: List<ShippedFulfillmentShipment>,
    ) {
        val (unlinkedFulfillmentShipments, prepackRecipesByVendorMatchToken) = transactor.callPrimaryReadOnly { session ->
            val unlinked = fulfillmentShipments.filter { fulfillmentShipment ->
                val existingDbFulfillmentShipment = FulfillmentShipmentQueries.singleOrNullByVendorAndExternalShipmentId(
                    session = session,
                    fulfillmentVendor = fulfillmentVendor,
                    externalShipmentId = fulfillmentShipment.externalShipmentId,
                )
                when {
                    existingDbFulfillmentShipment == null -> true
                    existingDbFulfillmentShipment.isLinked -> false
                    else -> existingDbFulfillmentShipment.fulfillmentRequestToken == fulfillmentRequestToken
                }
            }
            unlinked to findPrepackRecipesByVendorMatchToken(
                session = session,
                fulfillmentVendor = fulfillmentVendor,
                vendorMatchTokens = unlinked.flatMapTo(mutableSetOf()) { it.prepackVendorMatchTokens() },
            )
        }
        if (unlinkedFulfillmentShipments.isEmpty()) return

        backendShipmentFulfillmentClient.createShipmentsForFulfillment(
            fulfillmentOrderToken = fulfillmentOrderToken,
            shipmentsForFulfillment = unlinkedFulfillmentShipments.map {
                it.toShipmentDataForFulfillment(prepackRecipesByVendorMatchToken)
            },
        )
    }

    private fun findPrepackRecipesByVendorMatchToken(
        session: ReadSession,
        fulfillmentVendor: FulfillmentVendor,
        vendorMatchTokens: Set<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>>,
    ): Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, PrepackRecipe> {
        val prepackRecipesByVendorMatchToken = FulfillmentProductVendorMatchesQueries
            .findPrepackRecipesIncludingDeletedByVendorMatchTokens(
                session = session,
                fulfillmentVendor = fulfillmentVendor,
                vendorMatchTokens = vendorMatchTokens,
            )
        for (vendorMatchToken in vendorMatchTokens - prepackRecipesByVendorMatchToken.keys) {
            logger.error(
                message = "Skipping shipped prepack with no prepack recipe. " +
                    "This pack may have been added externally (e.g. promo pack in ShipBob).",
                metadata = CustomLogDetails.metadata("prepackVendorMatchToken" to vendorMatchToken.id),
            )
        }
        return prepackRecipesByVendorMatchToken
    }

    override fun setOnHoldByToken(fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>) {
        if (!env.isProduction) {
            logger.info(
                "Setting fulfillment shipment on hold by token. " +
                    "token: $fulfillmentShipmentToken",
            )
        }

        // TODO: Implement set on hold logic by token
    }

    override fun cancelByToken(fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>) {
        if (!env.isProduction) {
            logger.info(
                "Canceling fulfillment shipment by token. " +
                    "token: $fulfillmentShipmentToken",
            )
        }

        // TODO: Implement cancel logic by token
    }

    override fun findShipmentTokenByVendorAndExternalShipmentId(
        fulfillmentVendor: FulfillmentVendor,
        externalShipmentId: String,
    ): Token<FULFILLMENT_SHIPMENT>? {
        return transactor.callPrimaryReadOnly { session ->
            FulfillmentShipmentQueries.singleOrNullByVendorAndExternalShipmentId(
                session = session,
                fulfillmentVendor = fulfillmentVendor,
                externalShipmentId = externalShipmentId,
            )?.takeIf { it.isLinked }?.token
        }
    }

    override fun advanceToDelivered(
        fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>,
        deliveredAt: DateTime,
    ) {
        val shipmentToken = transactor.callPrimary { session ->
            val dbFulfillmentShipment = FulfillmentShipmentQueries.findByToken(session, fulfillmentShipmentToken)
            val shipmentToken = checkNotNull(dbFulfillmentShipment.shipmentToken) {
                "Fulfillment shipment ${fulfillmentShipmentToken.id} is not linked to a shipment yet"
            }
            if (dbFulfillmentShipment.fulfillmentShipmentStatus != FulfillmentShipmentStatus.DELIVERED) {
                dbFulfillmentShipment.markDelivered()
                session.update(dbFulfillmentShipment)
            }
            shipmentToken
        }

        backendShipmentFulfillmentClient.updateShipmentTrackingStatus(
            shipmentToken = shipmentToken,
            trackingStatus = ShipmentState.State.DELIVERED,
            eventTimestamp = deliveredAt,
        )
    }

    private fun findExistingFulfillmentShipment(
        session: ReadSession,
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        fulfillmentVendor: FulfillmentVendor,
        externalShipmentId: String,
    ): DbFulfillmentShipment? {
        val existingDbFulfillmentShipment = FulfillmentShipmentQueries.singleOrNullByVendorAndExternalShipmentId(
            session = session,
            fulfillmentVendor = fulfillmentVendor,
            externalShipmentId = externalShipmentId,
        ) ?: return null
        check(
            existingDbFulfillmentShipment.isLinked ||
                existingDbFulfillmentShipment.fulfillmentRequestToken == fulfillmentRequestToken,
        ) {
            "Unlinked fulfillment shipment ${existingDbFulfillmentShipment.token.id} for $fulfillmentVendor " +
                "shipment $externalShipmentId belongs to fulfillment request " +
                "${existingDbFulfillmentShipment.fulfillmentRequestToken.id}, not ${fulfillmentRequestToken.id}"
        }
        return existingDbFulfillmentShipment
    }
}

private fun ShippedFulfillmentShipment.toShipmentDataForFulfillment(
    prepackRecipesByVendorMatchToken: Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, PrepackRecipe>,
): ShipmentDataForFulfillment {
    val productOptionTokens = shippedFulfillmentProductIdentifiers
        .asSequence()
        .flatMap { it.expandedProductOptionTokens(prepackRecipesByVendorMatchToken) }
        .map { it.id }
        .distinct()
        .toList()
    check(productOptionTokens.isNotEmpty()) {
        "Shipment $externalShipmentId has no product option tokens, so it cannot be matched to brand orders."
    }
    return ShipmentDataForFulfillment(
        trackingNumber = trackingNumber,
        carrier = carrier,
        fulfillmentPrice = fulfillmentPrice,
        productOptionTokens = productOptionTokens,
    )
}

private fun ShippedFulfillmentShipment.prepackVendorMatchTokens(): Set<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>> =
    shippedFulfillmentProductIdentifiers.mapNotNullToSet { it.prepackVendorMatchToken }

private fun ShippedFulfillmentProductIdentifier.expandedProductOptionTokens(
    prepackRecipesByVendorMatchToken: Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, PrepackRecipe>,
): List<Token<PRODUCT_OPTION>> {
    val packVendorMatchToken = prepackVendorMatchToken ?: return listOfNotNull(productOptionToken)
    return prepackRecipesByVendorMatchToken[packVendorMatchToken]?.quantitiesByOption?.keys?.toList().orEmpty()
}

private fun ShippedFulfillmentProductIdentifier.resolveVendorMatchToken(
    productOptionTokensToVendorMatchTokens: Map<Token<PRODUCT_OPTION>, Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>>,
): Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>? {
    return prepackVendorMatchToken ?: productOptionToken?.let { productOptionTokensToVendorMatchTokens[it] }
}
