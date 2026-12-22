package com.faire.fulfillment.jobs

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.InternalGetOwningBrandsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.resilience.Resilience
import com.faire.shipments.backend_views.ShippingAddressQueries
import com.faire.shipping.fulfillment.jobs.PushFulfillmentRequestToVendorJob
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.fulfillment.service.FaireAccount
import com.faire.shipping.fulfillment.service.FulfillmentCreateOrderItem
import com.faire.shipping.fulfillment.service.FulfillmentCreateOrderRequest
import com.faire.shipping.fulfillment.service.FulfillmentCreateOrderResponse
import com.faire.shipping.fulfillment.service.FulfillmentCredentialContext
import com.faire.shipping.fulfillment.service.FulfillmentCredentialContext.BrandAccount
import com.faire.shipping.fulfillment.service.FulfillmentCredentialContext.ParentAccount
import com.faire.shipping.fulfillment.service.FulfillmentRequestSourceResolver
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.PrepackOrderAllocator.AllocatedOrderItem
import com.faire.shipping.fulfillment.service.PrepackOrderAllocator.FulfillmentRequestItem
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import com.faire.shipping.proto.FulfillmentRequest.PushStatus
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class PushFulfillmentRequestToVendorJobHandler @Inject internal constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val fulfillmentVendorClient: FulfillmentVendorClient,
    private val catalogsServiceClient: CatalogsServiceClient,
    private val fulfillmentSyncSettingsService: FulfillmentSyncSettingsService,
    private val resilience: Resilience,
    private val wireAdapter: WireAdapter,
    private val clock: Clock,
) : JobHandler<PushFulfillmentRequestToVendorJob> {

    override fun handle(job: PushFulfillmentRequestToVendorJob): JobRun {
        val fulfillmentData = loadFulfillmentData(job.fulfillmentRequestToken)

        val statusCheckResult = checkPushStatus(fulfillmentData)
        if (statusCheckResult != null) {
            return statusCheckResult
        }

        val credentialContext = resolveCredentialContext(fulfillmentData)
        if (credentialContext is BrandAccount &&
            !isOrderSyncEnabled(credentialContext.brandToken, fulfillmentData.fulfillmentVendor)
        ) {
            return JobRun.skip("ORDER_SYNC not enabled for brand")
        }

        val orderItems = fulfillmentData.items.map { item ->
            AllocatedOrderItem(
                vendorMatchToken = item.vendorMatchToken,
                productOptionToken = item.productOptionToken,
                isPrepack = item.isPrepack,
                quantity = item.quantity,
                itemType = item.itemType,
            )
        }
        return pushAndMarkFulfillmentRequest(
            credentialContext = credentialContext,
            fulfillmentData = fulfillmentData,
            orderItems = orderItems,
        )
    }

    private fun checkPushStatus(fulfillmentData: FulfillmentData): JobRun? {
        return when (fulfillmentData.pushStatus) {
            PushStatus.PUSHED -> JobRun.skip("Request already pushed")
            PushStatus.CANCELED -> {
                logger.info(
                    message = "Skipping order push - fulfillment request is CANCELED",
                    metadata = mapOf(
                        "fulfillmentRequestToken" to fulfillmentData.fulfillmentRequestToken.id,
                        "fulfillmentOrderToken" to fulfillmentData.fulfillmentOrderToken.id,
                        "sourceOrderReferenceId" to fulfillmentData.sourceOrderReferenceId.orEmpty(),
                    ),
                )
                JobRun.skip("Fulfillment request is CANCELED")
            }
            PushStatus.NOT_PUSHED, PushStatus.PENDING -> null
            PushStatus.PUSH_STATUS_UNKNOWN ->
                error("Unexpected push status for fulfillment request ${fulfillmentData.fulfillmentRequestToken.id}")
        }
    }

    private fun pushAndMarkFulfillmentRequest(
        credentialContext: FulfillmentCredentialContext,
        fulfillmentData: FulfillmentData,
        orderItems: List<AllocatedOrderItem>,
    ): JobRun {
        val createOrderRequest = buildCreateOrderRequest(fulfillmentData, orderItems)
        val response = executeCreateOrder(
            failureMetadata = createOrderFailureMetadata(credentialContext, fulfillmentData),
        ) {
            fulfillmentVendorClient.createOrder(
                credentialContext = credentialContext,
                request = createOrderRequest,
            )
        }

        transactor.callPrimary { session ->
            val dbFulfillmentRequest = FulfillmentRequestQueries.findByTokenForUpdate(
                session,
                fulfillmentData.fulfillmentRequestToken,
            )
            dbFulfillmentRequest.markOrderPushed(response.externalOrderId, clock.currentDateTime())
            session.save(dbFulfillmentRequest)
        }

        return JobRun.done()
    }

    private fun isOrderSyncEnabled(
        brandToken: Token<BRAND>,
        fulfillmentVendor: FulfillmentVendor,
    ): Boolean {
        val isOrderSyncEnabled = fulfillmentSyncSettingsService.isConfigEnabled(
            brandToken = brandToken,
            fulfillmentVendor = fulfillmentVendor,
            configType = FulfillmentConfigType.ORDER_SYNC,
        )
        if (!isOrderSyncEnabled) {
            logger.info(
                message = "Skipping order push - ORDER_SYNC not enabled",
                metadata = mapOf("brandToken" to brandToken.id),
            )
        }
        return isOrderSyncEnabled
    }

    private fun resolveCredentialContext(fulfillmentData: FulfillmentData): FulfillmentCredentialContext {
        val sourceOrderReferenceId = fulfillmentData.sourceOrderReferenceId
        return when {
            FulfillmentRequestSourceResolver.isBatchedFulfillmentOrder(
                sourceOrderReferenceId = sourceOrderReferenceId,
                fulfillmentOrderToken = fulfillmentData.fulfillmentOrderToken,
            ) -> ParentAccount(FaireAccount.SHIPBOB)
            FulfillmentRequestSourceResolver.isFulfillmentOrderReference(sourceOrderReferenceId) -> error(
                "Fulfillment request ${fulfillmentData.fulfillmentRequestToken.id} belongs to fulfillment order " +
                    "${fulfillmentData.fulfillmentOrderToken.id} but its sourceOrderReferenceId references a " +
                    "different fulfillment order $sourceOrderReferenceId",
            )
            else -> BrandAccount(getBrandTokenFromProducts(fulfillmentData.productTokens))
        }
    }

    private fun createOrderFailureMetadata(
        credentialContext: FulfillmentCredentialContext,
        fulfillmentData: FulfillmentData,
    ): Map<String, String> {
        val credentialMetadata = when (credentialContext) {
            is BrandAccount -> mapOf("brandToken" to credentialContext.brandToken.id)
            is ParentAccount -> mapOf("parentAccount" to credentialContext.account.name)
        }
        return credentialMetadata + mapOf(
            "fulfillmentRequestToken" to fulfillmentData.fulfillmentRequestToken.id,
            "fulfillmentOrderToken" to fulfillmentData.fulfillmentOrderToken.id,
            "sourceOrderReferenceId" to fulfillmentData.sourceOrderReferenceId.orEmpty(),
        )
    }

    private fun executeCreateOrder(
        failureMetadata: Map<String, String>,
        createOrder: () -> FulfillmentCreateOrderResponse,
    ): FulfillmentCreateOrderResponse {
        val retry = resilience.retry(maxAttempts = 3, initialIntervalMs = 1000L)
        try {
            return retry.execute("PushFulfillmentRequest_createOrder", createOrder)
        } catch (e: Exception) {
            logger.warn(
                e,
                "Failed to push fulfillment request to vendor",
                failureMetadata,
            )
            throw e
        }
    }

    private fun loadFulfillmentData(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>): FulfillmentData {
        val (requestData, requestItems) = transactor.callReplicaReadOnly { session ->
            loadRequestDataAndItems(session, fulfillmentRequestToken)
        }

        val vendorMatchTokens = requestItems.map { it.vendorMatchToken }
        val vendorMatchesByToken = if (vendorMatchTokens.isEmpty()) {
            mapOf()
        } else {
            transactor.callReplicaReadOnly { session ->
                FulfillmentProductVendorMatchesQueries
                    .findAllByTokens(session, vendorMatchTokens)
                    .associate { dbMatch ->
                        dbMatch.token to VendorMatchData(
                            token = dbMatch.token,
                            productToken = dbMatch.productToken,
                            productOptionToken = dbMatch.productOptionToken,
                            prepackRecipe = dbMatch.prepackRecipe,
                            vendorInventoryId = dbMatch.vendorInventoryId,
                            isDeleted = dbMatch.isDeleted,
                        )
                    }
            }
        }

        val activeItems = requestItems.map { item ->
            val match = vendorMatchesByToken.getValue(item.vendorMatchToken)
            validateMatchForItem(match, item.itemType, fulfillmentRequestToken)
            FulfillmentRequestItem(
                vendorMatchToken = match.token,
                productToken = match.productToken,
                productOptionToken = match.productOptionToken,
                prepackRecipe = match.prepackRecipe,
                vendorInventoryId = match.vendorInventoryId,
                quantity = item.quantity,
                itemType = item.itemType,
            )
        }

        return requestData.copy(
            items = activeItems,
            productTokens = vendorMatchesByToken.values.mapToSet { it.productToken },
        )
    }

    private fun loadRequestDataAndItems(
        session: ReadSession,
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
    ): Pair<FulfillmentData, List<RequestItemData>> {
        val dbFulfillmentRequest = FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken)
        val dbFulfillmentRequestItems = dbFulfillmentRequest.getFulfillmentRequestItems()
        val dbAddressView = ShippingAddressQueries.findByToken(session, dbFulfillmentRequest.shippingAddressToken)
        val address = wireAdapter.toWire(dbAddressView)

        val requestData = FulfillmentData(
            fulfillmentRequestToken = dbFulfillmentRequest.token,
            fulfillmentOrderToken = dbFulfillmentRequest.fulfillmentOrderToken,
            fulfillmentVendor = dbFulfillmentRequest.fulfillmentVendor,
            totalOrderValue = dbFulfillmentRequest.totalOrderValue,
            startFulfillmentAt = dbFulfillmentRequest.startFulfillmentAt,
            pushStatus = dbFulfillmentRequest.pushStatus,
            sourceOrderReferenceId = dbFulfillmentRequest.sourceOrderReferenceId,
            recipientName = dbFulfillmentRequest.recipientName,
            orderTags = dbFulfillmentRequest.orderTags,
            items = listOf(),
            address = address,
            productTokens = setOf(),
        )
        val requestItems = dbFulfillmentRequestItems.map { dbItem ->
            RequestItemData(
                vendorMatchToken = dbItem.fulfillmentProductVendorMatchToken,
                quantity = dbItem.fulfillmentQuantity,
                itemType = dbItem.itemType,
            )
        }
        return requestData to requestItems
    }

    private fun validateMatchForItem(
        match: VendorMatchData,
        itemType: FulfillmentRequestItemType,
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
    ) {
        if (match.isPrepack) {
            check(itemType == FulfillmentRequestItemType.REGULAR) {
                "Prepack FulfillmentProductVendorMatch ${match.token.id} cannot be used with itemType $itemType " +
                    "for fulfillment request ${fulfillmentRequestToken.id}"
            }
        } else {
            check(!match.isDeleted) {
                "FulfillmentProductVendorMatch ${match.token.id} is deleted (isDeleted=true); cannot push " +
                    "fulfillment request ${fulfillmentRequestToken.id}"
            }
            checkNotNull(match.productOptionToken) {
                "FulfillmentProductVendorMatch ${match.token.id} has no product option " +
                    "token (isDeleted=${match.isDeleted}); cannot push fulfillment " +
                    "request ${fulfillmentRequestToken.id}"
            }
        }
    }

    private fun getBrandTokenByProductToken(
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Token<BRAND>> {
        if (productTokens.isEmpty()) {
            return mapOf()
        }
        val response = catalogsServiceClient.internalGetOwningBrands(
            InternalGetOwningBrandsRequest(productTokens = productTokens.map { it.id }),
            timeout = Duration.ofSeconds(30),
        )
        return response.owningBrandProducts.mapNotNull { pair ->
            val productToken = pair.productToken?.toToken<PRODUCT>()
            val brandToken = pair.brandToken?.toToken<BRAND>()
            if (productToken != null && brandToken != null) productToken to brandToken else null
        }.toMap()
    }

    private fun getBrandTokenFromProducts(productTokens: Set<Token<PRODUCT>>): Token<BRAND> {
        val brandTokens = getBrandTokenByProductToken(productTokens).values.distinct()

        require(brandTokens.size == 1) {
            "FulfillmentRequest push only currently supports single brand requests (Shipbob API limitation)"
        }

        return brandTokens.first()
    }

    private fun buildCreateOrderRequest(
        data: FulfillmentData,
        orderItems: List<AllocatedOrderItem>,
    ): FulfillmentCreateOrderRequest {
        return FulfillmentCreateOrderRequest(
            fulfillmentRequestToken = data.fulfillmentRequestToken,
            fulfillmentOrderToken = data.fulfillmentOrderToken,
            totalOrderValue = data.totalOrderValue,
            startFulfillmentAt = data.startFulfillmentAt,
            items = orderItems.map { orderItem ->
                if (orderItem.isPrepack) {
                    FulfillmentCreateOrderItem(
                        quantity = orderItem.quantity,
                        itemType = orderItem.itemType,
                        prepackVendorMatchToken = orderItem.vendorMatchToken,
                    )
                } else {
                    FulfillmentCreateOrderItem(
                        productOptionToken = orderItem.productOptionToken,
                        quantity = orderItem.quantity,
                        itemType = orderItem.itemType,
                    )
                }
            },
            shippingAddress = data.address,
            sourceOrderReferenceId = data.sourceOrderReferenceId,
            recipientName = data.recipientName,
            orderTags = data.orderTags,
        )
    }

    private data class VendorMatchData(
        val token: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
        val productToken: Token<PRODUCT>,
        val productOptionToken: Token<PRODUCT_OPTION>?,
        val prepackRecipe: PrepackRecipe?,
        val vendorInventoryId: String,
        val isDeleted: Boolean,
    ) {
        val isPrepack: Boolean
            get() = prepackRecipe != null
    }

    private data class RequestItemData(
        val vendorMatchToken: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
        val quantity: Long,
        val itemType: FulfillmentRequestItemType,
    )

    private data class FulfillmentData(
        val fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        val fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        val fulfillmentVendor: FulfillmentVendor,
        val totalOrderValue: FaireMoney,
        val startFulfillmentAt: DateTime,
        val pushStatus: PushStatus,
        val sourceOrderReferenceId: String?,
        val recipientName: String?,
        val orderTags: List<String>,
        val items: List<FulfillmentRequestItem>,
        val address: Address,
        val productTokens: Set<Token<PRODUCT>>,
    )
}
