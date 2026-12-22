package com.faire.shipping.fulfillment.service

import com.faire.api.ApiException
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.InternalGetOwningBrandsRequest
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireMoney
import com.faire.shipments.backend_views.ShippingAddressQueries
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequest
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentRequestItem
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import com.faire.shipping.proto.FulfillmentRequest.FulfillmentStatus
import com.faire.shipping.proto.FulfillmentRequest.PushStatus
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)
private val OWNING_BRANDS_TIMEOUT = Duration.ofSeconds(30)

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@Singleton
internal class FulfillmentRequestService @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val dbFulfillmentRequestFactory: DbFulfillmentRequest.Factory,
    private val dbFulfillmentRequestItemFactory: DbFulfillmentRequestItem.Factory,
    private val fulfillmentVendorClient: FulfillmentVendorClient,
    private val catalogsServiceClient: CatalogsServiceClient,
    private val fulfillmentSyncCatalogProductsFetcher: FulfillmentSyncCatalogProductsFetcher,
) {

    fun createFulfillmentRequestWithFulfillmentOrder(
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        shippingAddressToken: Token<ADDRESS>,
        startFulfillmentAt: DateTime,
        totalOrderValue: FaireMoney,
        fulfillmentItems: List<ParsedFulfillmentItem>,
        sourceOrderReferenceId: String?,
        recipientName: String? = null,
        orderTags: List<String> = listOf(),
    ): Token<FULFILLMENT_REQUEST> {
        if (fulfillmentItems.any { it.itemType == FulfillmentRequestItemType.FULFILLMENT_REQUEST_ITEM_TYPE_UNKNOWN }) {
            throw ApiException.badRequest(
                message = "FULFILLMENT_REQUEST_ITEM_TYPE_UNKNOWN is not a valid item type",
            )
        }

        val preallocatedItems = allocatePrepackItemsIfNeeded(
            fulfillmentOrderToken = fulfillmentOrderToken,
            fulfillmentItems = fulfillmentItems,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
        )

        return try {
            transactor.callPrimary { session ->
                validateFulfillmentRequestDoesNotExist(session, fulfillmentOrderToken)
                validateShippingAddress(session, shippingAddressToken, recipientName)

                val resolvedItems = preallocatedItems ?: resolveValidatedFulfillmentItems(
                    session = session,
                    fulfillmentItems = fulfillmentItems,
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                )

                val dbFulfillmentRequest = createFulfillmentRequest(
                    session = session,
                    fulfillmentOrderToken = fulfillmentOrderToken,
                    shippingAddressToken = shippingAddressToken,
                    startFulfillmentAt = startFulfillmentAt,
                    totalOrderValue = totalOrderValue,
                    sourceOrderReferenceId = sourceOrderReferenceId,
                    recipientName = recipientName,
                    orderTags = orderTags,
                )

                createFulfillmentRequestItems(
                    session = session,
                    fulfillmentRequestToken = dbFulfillmentRequest.token,
                    resolvedItems = resolvedItems,
                )

                dbFulfillmentRequest.token
            }
        } catch (e: RuntimeException) {
            if (e is ApiException || !fulfillmentRequestExists(fulfillmentOrderToken)) throw e
            throw fulfillmentRequestAlreadyExists(fulfillmentOrderToken)
        }
    }

    private fun fulfillmentRequestExists(fulfillmentOrderToken: Token<FULFILLMENT_ORDER>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            FulfillmentRequestQueries.existsByFulfillmentOrderToken(session, fulfillmentOrderToken)
        }
    }

    private fun validateFulfillmentRequestDoesNotExist(
        session: ReadSession,
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
    ) {
        if (FulfillmentRequestQueries.existsByFulfillmentOrderToken(session, fulfillmentOrderToken)) {
            throw fulfillmentRequestAlreadyExists(fulfillmentOrderToken)
        }
    }

    private fun fulfillmentRequestAlreadyExists(fulfillmentOrderToken: Token<FULFILLMENT_ORDER>): ApiException {
        return ApiException.conflict(
            message = "Fulfillment request already exists for order: $fulfillmentOrderToken",
        )
    }

    private fun validateShippingAddress(
        session: ReadSession,
        shippingAddressToken: Token<ADDRESS>,
        recipientName: String?,
    ) {
        val address = ShippingAddressQueries.findByToken(session, shippingAddressToken)

        // Validate required fields match ShipbobOrderRequestConverter requirements
        if (address.name.isNullOrBlank() && recipientName.isNullOrBlank()) {
            throw ApiException.badRequest("address.name is required")
        }
        if (address.address1.isNullOrBlank()) {
            throw ApiException.badRequest("address.address1 is required")
        }
        if (address.city.isNullOrBlank()) {
            throw ApiException.badRequest("address.city is required")
        }
        if (address.postalCode.isBlank()) {
            throw ApiException.badRequest("address.postalCode is required")
        }
    }

    private fun resolveValidatedFulfillmentItems(
        session: ReadSession,
        fulfillmentItems: List<ParsedFulfillmentItem>,
        fulfillmentVendor: FulfillmentVendor,
    ): List<ResolvedFulfillmentRequestItem> {
        val resolution = resolveItemMatches(
            session = session,
            fulfillmentItems = fulfillmentItems,
            fulfillmentVendor = fulfillmentVendor,
        )
        if (resolution.unmappedTokens.isNotEmpty()) {
            throw ApiException.badRequest(
                message = "Some product options are not mapped: ${resolution.unmappedTokens}",
            )
        }
        val resolvedLooseItems = resolution.prepackResolution.looseItems.map { item ->
            ResolvedFulfillmentRequestItem(
                vendorMatchToken = resolution.looseOptionToVendorMatchToken.getValue(item.productOptionToken),
                quantity = item.quantity,
                itemType = item.itemType,
            )
        }
        return resolution.prepackResolution.resolvedPrepackItems + resolvedLooseItems
    }

    private fun resolveItemMatches(
        session: ReadSession,
        fulfillmentItems: List<ParsedFulfillmentItem>,
        fulfillmentVendor: FulfillmentVendor,
    ): ResolvedItemMatches {
        val prepackMatchesByProductToken = findPrepackMatchesByProductToken(
            session = session,
            fulfillmentItems = fulfillmentItems,
            fulfillmentVendor = fulfillmentVendor,
        )
        val prepackResolution = FulfillmentRequestItemResolver.resolvePrepacks(
            fulfillmentItems = fulfillmentItems,
            prepackMatchesByProductToken = prepackMatchesByProductToken,
        )
        val distinctLooseOptionTokens = prepackResolution.looseItems.map { it.productOptionToken }.distinct()
        val looseOptionToVendorMatchToken = findVendorMatchesByProductOptionTokens(
            session = session,
            productOptionTokens = distinctLooseOptionTokens,
            fulfillmentVendor = fulfillmentVendor,
        )
        val unmappedTokens = (
            prepackResolution.unmatchedPrepackItems.map { it.productOptionToken } +
                (distinctLooseOptionTokens - looseOptionToVendorMatchToken.keys)
            ).distinct()
        return ResolvedItemMatches(
            prepackResolution = prepackResolution,
            prepackMatchByToken = prepackMatchesByProductToken.values.flatten().associateBy { it.vendorMatchToken },
            looseOptionToVendorMatchToken = looseOptionToVendorMatchToken,
            unmappedTokens = unmappedTokens,
        )
    }

    private fun allocatePrepackItemsIfNeeded(
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        fulfillmentItems: List<ParsedFulfillmentItem>,
        fulfillmentVendor: FulfillmentVendor,
    ): List<ResolvedFulfillmentRequestItem>? {
        val hasPrepackCandidates = fulfillmentItems.any {
            it.itemType == FulfillmentRequestItemType.REGULAR && it.productCollectionToken != null
        }
        if (!hasPrepackCandidates) {
            return null
        }

        val resolvedMatches = transactor.callPrimaryReadOnly { session ->
            resolveItemMatches(
                session = session,
                fulfillmentItems = fulfillmentItems,
                fulfillmentVendor = fulfillmentVendor,
            )
        }
        if (resolvedMatches.unmappedTokens.isNotEmpty() || resolvedMatches.prepackResolution.resolvedPrepackItems.isEmpty()) {
            return null
        }

        val allocatorItems = toAllocatorItems(resolvedMatches)
        val prepackAllocatorItems = allocatorItems.filter { it.prepackRecipe != null }

        val fallbackBrandByProductToken = fetchFallbackEligibleBrandByProductToken(
            fulfillmentOrderToken = fulfillmentOrderToken,
            prepackItems = prepackAllocatorItems,
        ) ?: return null

        val (packOnlyItems, fallbackCandidateItems) = allocatorItems.partition { item ->
            item.prepackRecipe != null && item.productToken !in fallbackBrandByProductToken
        }
        val fallbackPrepackItems = fallbackCandidateItems.filter { it.prepackRecipe != null }
        if (fallbackPrepackItems.isEmpty()) {
            return null
        }

        val availablePacksByInventoryId = fetchAvailablePacksByInventoryId(
            fulfillmentOrderToken = fulfillmentOrderToken,
            prepackItems = fallbackPrepackItems,
            brandTokenByProductToken = fallbackBrandByProductToken,
        ) ?: return null

        val optionTokensNeedingFallback = PrepackOrderAllocator.findOptionTokensNeedingLooseFallback(
            items = fallbackCandidateItems,
            availablePacksByInventoryId = availablePacksByInventoryId,
        )
        if (optionTokensNeedingFallback.isEmpty()) {
            return null
        }

        val fallbackLooseMatchByOptionToken = transactor.callPrimaryReadOnly { session ->
            findVendorMatchesByProductOptionTokens(
                session = session,
                productOptionTokens = optionTokensNeedingFallback,
                fulfillmentVendor = fulfillmentVendor,
            )
        }
        val allocationResult = PrepackOrderAllocator.allocate(
            items = fallbackCandidateItems,
            availablePacksByInventoryId = availablePacksByInventoryId,
            looseMatchTokenByOptionToken = fallbackLooseMatchByOptionToken,
        )
        if (allocationResult.missingLooseOptionTokens.isNotEmpty()) {
            val missingIds = allocationResult.missingLooseOptionTokens.map { it.id }.sorted()
            logger.warn(
                message = "Keeping prepack items as-is - missing active loose vendor matches for fallback",
                metadata = CustomLogDetails.metadata(
                    "fulfillmentOrderToken" to fulfillmentOrderToken.id,
                    "missingOptionTokens" to missingIds.joinToString(","),
                ),
            )
            return null
        }

        val allocatedItems = allocationResult.orderItems.map { allocatedItem ->
            ResolvedFulfillmentRequestItem(
                vendorMatchToken = allocatedItem.vendorMatchToken,
                quantity = allocatedItem.quantity,
                itemType = allocatedItem.itemType,
            )
        }
        val packOnlyOrderItems = packOnlyItems.map { item ->
            ResolvedFulfillmentRequestItem(
                vendorMatchToken = item.vendorMatchToken,
                quantity = item.quantity,
                itemType = item.itemType,
            )
        }
        return allocatedItems + packOnlyOrderItems
    }

    private fun toAllocatorItems(
        resolvedMatches: ResolvedItemMatches,
    ): List<PrepackOrderAllocator.FulfillmentRequestItem> {
        val prepackItems = resolvedMatches.prepackResolution.resolvedPrepackItems.map { item ->
            val match = resolvedMatches.prepackMatchByToken.getValue(item.vendorMatchToken)
            PrepackOrderAllocator.FulfillmentRequestItem(
                vendorMatchToken = item.vendorMatchToken,
                productToken = match.productToken,
                productOptionToken = null,
                prepackRecipe = match.prepackRecipe,
                vendorInventoryId = match.vendorInventoryId,
                quantity = item.quantity,
                itemType = item.itemType,
            )
        }
        val fallbackProductToken = prepackItems.first().productToken
        val looseItems = resolvedMatches.prepackResolution.looseItems.map { item ->
            PrepackOrderAllocator.FulfillmentRequestItem(
                vendorMatchToken = resolvedMatches.looseOptionToVendorMatchToken.getValue(item.productOptionToken),
                productToken = item.productToken ?: fallbackProductToken,
                productOptionToken = item.productOptionToken,
                prepackRecipe = null,
                vendorInventoryId = "",
                quantity = item.quantity,
                itemType = item.itemType,
            )
        }
        return prepackItems + looseItems
    }

    private fun fetchFallbackEligibleBrandByProductToken(
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        prepackItems: List<PrepackOrderAllocator.FulfillmentRequestItem>,
    ): Map<Token<PRODUCT>, Token<BRAND>>? {
        return try {
            val brandTokenByProductToken = getBrandTokenByProductToken(prepackItems.map { it.productToken }.distinct())
            val productTokensByBrand = linkedMapOf<Token<BRAND>, MutableSet<Token<PRODUCT>>>()
            for (item in prepackItems) {
                val brandToken = brandTokenByProductToken[item.productToken]
                if (brandToken == null) {
                    logger.warn(
                        message = "Keeping prepack items as-is - no owning brand found for prepack product",
                        metadata = CustomLogDetails.metadata(
                            "fulfillmentOrderToken" to fulfillmentOrderToken.id,
                            "productToken" to item.productToken.id,
                        ),
                    )
                    return null
                }
                productTokensByBrand.getOrPut(brandToken) { linkedSetOf() }.add(item.productToken)
            }

            val fallbackEligibleProductTokens = productTokensByBrand.flatMap { (brandToken, productTokens) ->
                fulfillmentSyncCatalogProductsFetcher.fetchNonDeletedByTokens(brandToken, productTokens)
                    .mapNotNull { product ->
                        product.token?.toToken<PRODUCT>()?.takeIf { (product.unitMultiplier ?: 1L) <= 1L }
                    }
            }.toSet()

            brandTokenByProductToken.filterKeys { it in fallbackEligibleProductTokens }
        } catch (e: Exception) {
            logger.warn(
                message = "Keeping prepack items as-is - failed to fetch Catalogs brand or product data",
                metadata = CustomLogDetails.metadata(
                    "fulfillmentOrderToken" to fulfillmentOrderToken.id,
                ),
                throwable = e,
            )
            null
        }
    }

    private fun fetchAvailablePacksByInventoryId(
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        prepackItems: List<PrepackOrderAllocator.FulfillmentRequestItem>,
        brandTokenByProductToken: Map<Token<PRODUCT>, Token<BRAND>>,
    ): Map<String, Long>? {
        return try {
            val inventoryIdsByBrand = linkedMapOf<Token<BRAND>, MutableSet<String>>()
            for (item in prepackItems) {
                val brandToken = brandTokenByProductToken.getValue(item.productToken)
                inventoryIdsByBrand.getOrPut(brandToken) { linkedSetOf() }.add(item.vendorInventoryId)
            }

            val availablePacksByInventoryId = mutableMapOf<String, Long>()
            for ((brandToken, inventoryIds) in inventoryIdsByBrand) {
                for (inventoryIdBatch in inventoryIds.chunked(FulfillmentVendorClient.PAGE_SIZE_DEFAULT)) {
                    val fetchedInventoryItems = fulfillmentVendorClient.fetchVendorInventoryByIds(
                        brandToken = brandToken,
                        inventoryIds = inventoryIdBatch,
                    )
                    for (inventoryItem in fetchedInventoryItems) {
                        availablePacksByInventoryId[inventoryItem.vendorInventoryId] =
                            inventoryItem.fulfillableQuantity ?: 0L
                    }
                }
            }
            availablePacksByInventoryId
        } catch (e: Exception) {
            logger.warn(
                message = "Keeping prepack items as-is - failed to fetch ShipBob prepack inventory",
                metadata = CustomLogDetails.metadata(
                    "fulfillmentOrderToken" to fulfillmentOrderToken.id,
                ),
                throwable = e,
            )
            null
        }
    }

    private fun getBrandTokenByProductToken(
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Token<BRAND>> {
        val response = catalogsServiceClient.internalGetOwningBrands(
            InternalGetOwningBrandsRequest(productTokens = productTokens.map { it.id }),
            timeout = OWNING_BRANDS_TIMEOUT,
        )
        return response.owningBrandProducts.mapNotNull { pair ->
            val productToken = pair.productToken?.toToken<PRODUCT>()
            val brandToken = pair.brandToken?.toToken<BRAND>()
            if (productToken != null && brandToken != null) productToken to brandToken else null
        }.toMap()
    }

    fun findUnmappedProductOptionTokens(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        fulfillmentVendor: FulfillmentVendor,
    ): List<Token<PRODUCT_OPTION>> {
        val distinctProductOptionTokens = productOptionTokens.distinct()
        if (distinctProductOptionTokens.isEmpty()) {
            return listOf()
        }

        return transactor.callPrimaryReadOnly { session ->
            val mappedProductOptionTokens = findVendorMatchesByProductOptionTokens(
                session = session,
                productOptionTokens = distinctProductOptionTokens,
                fulfillmentVendor = fulfillmentVendor,
            ).keys
            (distinctProductOptionTokens - mappedProductOptionTokens).toList()
        }
    }

    fun findUnmappedProductOptionTokensForItems(
        fulfillmentItems: List<ParsedFulfillmentItem>,
        fulfillmentVendor: FulfillmentVendor,
    ): List<Token<PRODUCT_OPTION>> {
        if (fulfillmentItems.isEmpty()) {
            return listOf()
        }

        return transactor.callPrimaryReadOnly { session ->
            resolveItemMatches(
                session = session,
                fulfillmentItems = fulfillmentItems,
                fulfillmentVendor = fulfillmentVendor,
            ).unmappedTokens
        }
    }

    private fun findVendorMatchesByProductOptionTokens(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        fulfillmentVendor: FulfillmentVendor,
    ): Map<Token<PRODUCT_OPTION>, Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>> {
        return FulfillmentProductVendorMatchesQueries.findTokensByProductOptionTokensAndVendor(
            session = session,
            productOptionTokens = productOptionTokens,
            fulfillmentVendor = fulfillmentVendor,
        )
    }

    private fun createFulfillmentRequest(
        session: WriteSession,
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        shippingAddressToken: Token<ADDRESS>,
        startFulfillmentAt: DateTime,
        totalOrderValue: FaireMoney,
        sourceOrderReferenceId: String?,
        recipientName: String?,
        orderTags: List<String>,
    ): DbFulfillmentRequest {
        return dbFulfillmentRequestFactory.create(
            session = session,
            fulfillmentOrderToken = fulfillmentOrderToken,
            shippingAddressToken = shippingAddressToken,
            startFulfillmentAt = startFulfillmentAt,
            totalOrderValue = totalOrderValue,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            sourceOrderReferenceId = sourceOrderReferenceId,
            recipientName = recipientName,
            orderTags = orderTags,
            pushStatus = PushStatus.NOT_PUSHED,
            fulfillmentStatus = FulfillmentStatus.NOT_STARTED,
        )
    }

    private fun findPrepackMatchesByProductToken(
        session: ReadSession,
        fulfillmentItems: List<ParsedFulfillmentItem>,
        fulfillmentVendor: FulfillmentVendor,
    ): Map<Token<PRODUCT>, List<PrepackVendorMatch>> {
        val productTokens = fulfillmentItems
            .asSequence()
            .filter { it.itemType == FulfillmentRequestItemType.REGULAR && it.productCollectionToken != null }
            .mapNotNull { it.productToken }
            .distinct()
            .toList()
        if (productTokens.isEmpty()) {
            return mapOf()
        }
        return FulfillmentProductVendorMatchesQueries.findPrepackMatchesByProductTokens(
            session = session,
            fulfillmentVendor = fulfillmentVendor,
            productTokens = productTokens,
        ).mapNotNull { match ->
            val recipe = match.prepackRecipe ?: return@mapNotNull null
            PrepackVendorMatch(
                vendorMatchToken = match.token,
                productToken = match.productToken,
                prepackRecipe = recipe,
                lastSyncedAt = match.lastSyncedAt,
                isDeleted = match.isDeleted,
                vendorInventoryId = match.vendorInventoryId,
            )
        }.groupBy { it.productToken }
    }

    private fun createFulfillmentRequestItems(
        session: WriteSession,
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        resolvedItems: List<ResolvedFulfillmentRequestItem>,
    ) {
        for (item in resolvedItems) {
            dbFulfillmentRequestItemFactory.create(
                session = session,
                fulfillmentRequestToken = fulfillmentRequestToken,
                fulfillmentProductVendorMatchToken = item.vendorMatchToken,
                fulfillmentQuantity = item.quantity,
                itemType = item.itemType,
            )
        }
    }
}

internal data class ParsedFulfillmentItem(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val quantity: Long,
    val itemType: FulfillmentRequestItemType = FulfillmentRequestItemType.REGULAR,
    val productCollectionToken: Token<PREPACK>? = null,
    val productToken: Token<PRODUCT>? = null,
)

private data class ResolvedItemMatches(
    val prepackResolution: PrepackResolutionResult,
    val prepackMatchByToken: Map<Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>, PrepackVendorMatch>,
    val looseOptionToVendorMatchToken: Map<Token<PRODUCT_OPTION>, Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>>,
    val unmappedTokens: List<Token<PRODUCT_OPTION>>,
)
