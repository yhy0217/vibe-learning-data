package com.faire.test.shop_integration.clients.faire

import com.faire.address.Country
import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.products.inventory.FakeBackendCatalogsInventoryStore
import com.faire.catalogs.proto.InternalGetProductsForBrandRequest
import com.faire.catalogs.proto.InternalUnpublishProductRequest
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesRequest
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.proto.UpdateProductResponse
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_DISCOUNT
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.ORDER
import com.faire.common.TokenType.ORDER_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.common.isValidTokenOf
import com.faire.common.nullIfEmpty
import com.faire.common.test.ResettableFake
import com.faire.common.toIso8601
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toDateTimeFromIso8601OrThrow
import com.faire.core.time.TestClock
import com.faire.images.toImage
import com.faire.persistence.Transactor
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.Address
import com.faire.proto.data.Brand
import com.faire.proto.data.Brand.PrimaryCategory.APPAREL
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.OrderItem
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.products.DeleteProductRequest
import com.faire.proto.video.ImportProductVideoRequest
import com.faire.proto.video.ImportProductVideoResponse
import com.faire.retailers.internal_service.CreateImageRequest
import com.faire.retailers.internal_service.CreateImageResponse
import com.faire.retailers.internal_service.CreateInternalProductRequest
import com.faire.retailers.internal_service.CreateInternalProductResponse
import com.faire.retailers.internal_service.DoesTaxonomyTypeExistResponse
import com.faire.retailers.internal_service.FetchEntitiesRequest
import com.faire.retailers.internal_service.FetchEntitiesResponse
import com.faire.retailers.internal_service.GetInternalBrandOrderResponse
import com.faire.retailers.internal_service.GetInternalBrandOrdersForBrandResponse
import com.faire.retailers.internal_service.InternalBrandDiscount.DiscountType
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalCancelBrandOrderResponse
import com.faire.retailers.internal_service.InternalCreateShipmentsFromManualSubmissionResponse
import com.faire.retailers.internal_service.InternalGetBrandInfoResponse
import com.faire.retailers.internal_service.InternalGetBrandOnboardingInformationResponse
import com.faire.retailers.internal_service.InternalManualSubmissionShipment
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.retailers.internal_service.InternalProduct
import com.faire.retailers.internal_service.InternalShipment
import com.faire.retailers.internal_service.InternalUpdateShipmentsFromShopifyFulfillmentsRequest
import com.faire.retailers.internal_service.InternalUpdateShipmentsFromShopifyFulfillmentsResponse
import com.faire.retailers.internal_service.UpdateInternalProductPricesRequest
import com.faire.retailers.internal_service.UpdateInternalProductPricesResponse
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.exception.EntityNotFoundException
import com.faire.shop_integration.faire.BrandFaireInternalClient
import com.faire.shop_integration.logging.LoggerExtensions.testAction
import com.faire.shop_integration.logging.LoggerExtensions.testInfo
import com.faire.shop_integration.util.toInstantFromIso8601
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import com.faire.catalogs.proto.InternalCreateProductRequest as CatalogsInternalCreateProductRequest
import com.faire.images.createImage as createImageEvent

private val logger = Logger.getLogger(ProductArea.FAIRESYNC)

private val DEFAULT_CURRENCY: CurrencyUnit = CurrencyUnit.CAD

private val DEFAULT_BRAND_PRIMARY_CATEGORY: Brand.PrimaryCategory = APPAREL

private val PRE_PROCESSING_STATES: Set<BrandOrder.State> = setOf(
    BrandOrder.State.NEW,
    BrandOrder.State.BRAND_CONTACTED,
    BrandOrder.State.CANCELED,
    BrandOrder.State.BACKORDERED,
    BrandOrder.State.PENDING_RETAILER_CONFIRMATION,
)

@Singleton
@TagProductArea(ProductArea.FAIRESYNC)
@Suppress("LargeClass")
class FakeBrandFaireInternalClient @Inject internal constructor(
    private val clock: TestClock,
    private val transactor: Transactor,
    private val fakeCatalogsInventoryStore: FakeBackendCatalogsInventoryStore,
    private val fakeCatalogsRPCServiceClient: FakeCatalogsRPCServiceClient,
    private val serviceEventFixture: ServiceEventFixture,
) : BrandFaireInternalClient, ResettableFake {
    var failOnPage: Int? = null
    var productCreationApiFailureException: ApiFailureException? = null
    var cancelBrandOrderApiFailureException: ApiFailureException? = null
    var getBrandOrderApiFailureException: ApiFailureException? = null
    var updateShipmentsFromShopifyFulfillmentsApiFailureException: ApiFailureException? = null
    var updateShipmentsFromShopifyFulfillmentsResponse: InternalUpdateShipmentsFromShopifyFulfillmentsResponse =
        InternalUpdateShipmentsFromShopifyFulfillmentsResponse()
    var upsertShipmentsFromManualSubmissionApiFailureException: ApiFailureException? = null
    var productPriceUpdateApiFailureException: ApiFailureException? = null
    var lastShippingCostSyncRequest: InternalUpdateShipmentsFromShopifyFulfillmentsRequest? = null

    /**
     * Used to simulate multiple failures in a row for testing retries, fallbacks, etc.
     *
     * Use null to simulate a successful intermediary response.
     *
     * Example:
     * brandFaireInternalClient.productCreationApiFailureExceptionQueue.add(
     *    ApiFailureException(...), // first request fails
     *    null, // second request succeeds
     *    ApiFailureException(...), // third request fails
     * )
     */
    val productCreationApiFailureExceptionQueue: MutableList<ApiFailureException?> = mutableListOf()

    /**
     * Used to simulate multiple failures in a row for product updates.
     * Use null to simulate a successful intermediary response.
     *
     * Example:
     * brandFaireInternalClient.productUpdateApiFailureExceptionQueue.add(
     *    ApiFailureException(...), // first request fails
     *    null, // second request succeeds
     *    ApiFailureException(...), // third request fails
     * )
     */
    val productUpdateApiFailureExceptionQueue: MutableList<ApiFailureException?> = mutableListOf()

    val productUpdateApiFailureAfterApplyExceptionQueue: MutableList<ApiFailureException?> = mutableListOf()

    // Simulate non api failures despite expecting only api failures from endpoints to cover pathological edge cases
    var productCreationNonApiFailureException: Exception? = null
    var productFetchingNonApiFailureException: Exception? = null

    val productVideoImportRequests: MutableList<ImportProductVideoRequest> = mutableListOf()
    var productVideoImportFailureByRequest: (ImportProductVideoRequest) -> ApiFailureException? = { null }

    // Used to simulate failures on individual product creations without blocking others
    var productCreationFailureByRequest: (CreateInternalProductRequest) -> ApiFailureException? = { null }

    var brandPrimaryCategory: Brand.PrimaryCategory? = DEFAULT_BRAND_PRIMARY_CATEGORY

    val orderToBrandOrderTokenMap: MutableMap<Token<ORDER>, List<Token<BRAND_ORDER>>> = mutableMapOf()

    private val brandOrders = mutableListOf<InternalBrandOrder>()
    private val previousImageCreationResponses = mutableMapOf<String, CreateImageResponse>()
    private val taxonomyTypeExistenceMap = mutableMapOf<String, Boolean>()
    private val productTokenToTaxonomyType = mutableMapOf<String, String>()
    private val requestedImageCreationResponses: MutableMap<String, Pair<Int, CreateImageResponse>> = mutableMapOf()
    private val defaultOrdersPageSize = 50L
    private val productCreationRequests = mutableListOf<CreateInternalProductRequest>()
    private var lastUpdateProductRequest: UpdateProductRequest? = null

    override fun reset() {
        failOnPage = null
        productCreationApiFailureException = null
        cancelBrandOrderApiFailureException = null
        getBrandOrderApiFailureException = null
        updateShipmentsFromShopifyFulfillmentsApiFailureException = null
        updateShipmentsFromShopifyFulfillmentsResponse = InternalUpdateShipmentsFromShopifyFulfillmentsResponse()
        upsertShipmentsFromManualSubmissionApiFailureException = null
        productPriceUpdateApiFailureException = null
        productCreationApiFailureExceptionQueue.clear()
        productUpdateApiFailureExceptionQueue.clear()
        productUpdateApiFailureAfterApplyExceptionQueue.clear()
        productCreationNonApiFailureException = null
        productFetchingNonApiFailureException = null
        productCreationFailureByRequest = { null }
        productVideoImportRequests.clear()
        productVideoImportFailureByRequest = { null }
        brandPrimaryCategory = DEFAULT_BRAND_PRIMARY_CATEGORY
        orderToBrandOrderTokenMap.clear()
        brandOrders.clear()
        previousImageCreationResponses.clear()
        taxonomyTypeExistenceMap.clear()
        productTokenToTaxonomyType.clear()
        requestedImageCreationResponses.clear()
        productCreationRequests.clear()
        clearLastUpdateProductRequest()
        clearUpdateShipmentsFromShopifyFulfillmentsCalls()
        lastShippingCostSyncRequest = null
        clearUpsertShipmentsFromManualSubmissionCalls()
    }

    override fun getBrandOrder(
        brandOrderToken: Token<BRAND_ORDER>,
    ): GetInternalBrandOrderResponse {
        check(!transactor.inTransaction())
        if (getBrandOrderApiFailureException != null) {
            throw getBrandOrderApiFailureException!!
        }
        val brandOrder = brandOrders.firstOrNull { it.token == brandOrderToken.id }
            ?: throw EntityNotFoundException("Not found brand order: $brandOrderToken")

        return GetInternalBrandOrderResponse(brandOrder = brandOrder)
    }

    override fun cancelBrandOrder(
        brandOrderToken: Token<BRAND_ORDER>,
        cancelReason: BrandOrder.CancelReason,
        adminNote: String?,
    ): InternalCancelBrandOrderResponse {
        check(!transactor.inTransaction())
        if (cancelBrandOrderApiFailureException != null) {
            throw cancelBrandOrderApiFailureException!!
        }

        val brandOrder = brandOrders.firstOrNull { it.token == brandOrderToken.id }
            ?: throw EntityNotFoundException("Not found brand order: $brandOrderToken")

        if (brandOrder.state in listOf(
                BrandOrder.State.SHIPPED,
                BrandOrder.State.DELIVERED,
            )
        ) {
            return InternalCancelBrandOrderResponse(
                isSuccessful = false,
            )
        }

        updateOrder(brandOrder.copy(state = BrandOrder.State.CANCELED, cancelReason = cancelReason))
        return InternalCancelBrandOrderResponse(
            isSuccessful = true,
        )
    }

    override fun getBrandOrdersForBrandWithCursor(
        requestedLimit: Int?,
        cursorString: String?,
        brandToken: Token<BRAND>,
        updatedAtMin: String?,
        createdAtMin: String?,
        brandContactedAtMin: String?,
    ): GetInternalBrandOrdersForBrandResponse {
        check(!transactor.inTransaction())
        if (cursorString == null) {
            require(requestedLimit == null || requestedLimit < 500)
        } else {
            require(requestedLimit == null)
            require(updatedAtMin == null)
            require(createdAtMin == null)
        }

        val cursor = if (cursorString.isNullOrBlank()) { // If cursor is null, we're looking for the First page
            BrandOrderCursor(
                requestedPage = 1,
                requestedLimit = requestedLimit ?: defaultOrdersPageSize.toInt(),
                createdAtMin = createdAtMin?.toDateTimeFromIso8601OrThrow(),
                updatedAtMin = updatedAtMin?.toDateTimeFromIso8601OrThrow(),
                brandContactedAtMin = brandContactedAtMin?.toDateTimeFromIso8601OrThrow(),
            )
        } else {
            BrandOrderCursor.fromString(cursorString)
        }
        val brandOrders = getBrandOrdersWithFilters(
            requestedLimit = cursor.requestedLimit,
            requestedPage = cursor.requestedPage,
            updatedAtMin = cursor.updatedAtMin?.toIso8601(),
            createdAtMin = cursor.createdAtMin?.toIso8601(),
        )
        return GetInternalBrandOrdersForBrandResponse(
            brandOrders = brandOrders,
            nextPageCursor = if (brandOrders.isNotEmpty()) cursor.nextCursor().toCursorString() else null,
        )
    }

    private fun getBrandOrdersWithFilters(
        requestedLimit: Int,
        requestedPage: Int,
        updatedAtMin: String?,
        createdAtMin: String?,
    ): List<InternalBrandOrder> {
        require(requestedLimit in 10..50)
        require(requestedPage > 0)

        if (failOnPage != null && failOnPage == requestedPage) {
            logger.testInfo { "getBrandOrdersWithFilters: intentionally failing request" }
            throw ApiFailureException(
                ApiFailure(
                    requestMethod = "GET",
                    message = "requested failure",
                    reason = ApiFailureReason.NETWORK_ERROR,
                ),
            )
        }

        val updatedAtMillis = updatedAtMin?.toInstantFromIso8601()?.toEpochMilli()
        val createdAtMillis = createdAtMin?.toInstantFromIso8601()?.toEpochMilli()

        val resultBrandOrders = brandOrders.asSequence()
            .filter { order ->
                updatedAtMillis == null || order.updatedAt == null || order.updatedAt!! >= updatedAtMillis
            }.filter { order ->
                createdAtMillis == null || order.createdAt == null || order.createdAt!! >= createdAtMillis
            }.getPage(requestedPage, requestedLimit)

        logger.testInfo {
            "Found ${resultBrandOrders.size} Faire brand orders [tokens=${resultBrandOrders.map { it.token }}]"
        }

        return resultBrandOrders
    }

    fun createOrderWithDefaults(
        brandOrder: InternalBrandOrder = InternalBrandOrder(),
        applyTimestamps: Boolean = true,
    ): InternalBrandOrder {
        val now = clock.currentTimeMillis()
        val brandOrderToken = Token.generate<BRAND_ORDER>().id
        val items = brandOrder.items.ifEmpty { listOf(InternalOrderItem()) }
        val brandOrderState = brandOrder.state ?: BrandOrder.State.NEW
        if (brandOrderState !in PRE_PROCESSING_STATES) {
            requireNotNull(brandOrder.processingAt)
        }
        val brandToken = validatedTokenString<BRAND>(brandOrder.brandToken, BRAND)
        val timestampedBrandOrder = brandOrder.copy(
            token = brandOrderToken,
            retailerToken = validatedTokenString<TokenType.RETAILER>(brandOrder.retailerToken, TokenType.RETAILER),
            brandToken = brandToken,
            retailerName = brandOrder.retailerName ?: "Fake Company",
            state = brandOrderState,
            brandCurrency = brandOrder.brandCurrency ?: CurrencyUnit.USD,
            version = brandOrder.version ?: 1,
            billingAddress = brandOrder.billingAddress?.copy(
                token = validatedTokenString<ADDRESS>(brandOrder.billingAddress?.token, ADDRESS),
            ) ?: Address(
                token = Token.generate<ADDRESS>().id,
                address1 = "123 Fake st.",
                city = "Seattle",
                state = "Washington",
                postalCode = "90293",
                country = Country.USA.name,
            ),
            shippingAddress = brandOrder.shippingAddress?.copy(
                token = validatedTokenString<ADDRESS>(brandOrder.shippingAddress?.token, ADDRESS),
            ) ?: Address(
                token = Token.generate<ADDRESS>().id,
                address1 = "321 Fake st.",
                city = "Toronto",
                state = "Ontario",
                postalCode = "M1M2L2",
                country = Country.CAN.name,
            ),
            items = items.map { item ->
                // FIXME: this function should require real [product] tokens, because otherwise you are
                //        creating invalid order data.
                val productToken = validatedTokenString<PRODUCT>(item.productToken, PRODUCT)
                item.copy(
                    token = Token.generate<ORDER_ITEM>().id,
                    state = item.state ?: OrderItem.State.WAITING_ON_ORDER,
                    orderToken = brandOrderToken,
                    productToken = productToken,
                    // FIXME: this function should require [product_option] tokens, because they need to have
                    //        a relationship with their parent [product]s
                    productOptionToken = validatedTokenString<PRODUCT_OPTION>(item.productOptionToken, PRODUCT_OPTION),
                    productName = item.productName ?: "A product",
                    brandName = item.brandName ?: "brand",
                    brandToken = brandToken,
                    productOptionName = item.productOptionName ?: "default",
                    quantity = item.quantity ?: 1,
                    wholesalePriceCents = item.wholesalePriceCents ?: 100_00,
                    retailPriceCents = item.retailPriceCents ?: 200_00,
                    retailPrice = item.retailPrice ?: FaireMoney(200_00, "USD"),
                    wholesalePrice = item.wholesalePrice ?: FaireMoney(100_00, "USD"),
                    productImage = item.productImage ?: Image(
                        url = "https://lol.cats.com/can-i-haz-cheezburger.png",
                        width = 640,
                        height = 640,
                        sequence = 1,
                        tags = listOf("lol", "cats", "awesome"),
                    ),
                    productOptionImage = item.productOptionImage ?: Image(
                        url = "https://lol.cats.com/monorail-cat.png",
                        width = 640,
                        height = 640,
                        sequence = 2,
                        tags = listOf("lol", "cats", "awesome"),
                    ),
                    createdAt = now,
                    updatedAt = now,
                    version = item.version ?: 1,
                    brandPriceCents = item.brandPriceCents ?: 420,
                    includesTester = item.includesTester ?: false,
                    testerPriceCents = item.testerPriceCents,
                )
            },
            discounts = brandOrder.discounts.map { discount ->
                require(
                    discount.type == DiscountType.NONE ||
                        discount.type == DiscountType.FLAT_AMOUNT && discount.amount != null ||
                        discount.type == DiscountType.PERCENTAGE && discount.bps != null,
                )
                discount.copy(
                    token = Token.generate<BRAND_DISCOUNT>().id,
                    includesFreeShipping = discount.includesFreeShipping ?: false,
                )
            },
            createdAt = if (applyTimestamps) {
                now
            } else {
                brandOrder.createdAt
            },
            updatedAt = if (applyTimestamps) {
                now
            } else {
                brandOrder.updatedAt
            },
            brandContactedAt = if (applyTimestamps) {
                now
            } else {
                brandOrder.brandContactedAt
            },
        )
        brandOrders.add(timestampedBrandOrder)
        logger.testAction { "Created order ${timestampedBrandOrder.token} at $now" }
        return timestampedBrandOrder
    }

    fun createAlreadyDeliveredOrder(): InternalBrandOrder {
        return createOrderWithDefaults(
            InternalBrandOrder(
                state = BrandOrder.State.DELIVERED,
                processingAt = clock.currentTimeMillis(),
                items = listOf(InternalOrderItem(state = OrderItem.State.DELIVERED)),
            ),
        )
    }

    fun createOrderWithItemsHavingQuantity(
        state: BrandOrder.State,
        quantities: List<Long>,
    ): InternalBrandOrder {
        return createOrderWithDefaults(
            InternalBrandOrder(
                state = state,
                processingAt = clock.currentTimeMillis(),
                items = quantities.map { quantity ->
                    InternalOrderItem(quantity = quantity)
                },
            ),
        )
    }

    fun updateOrder(brandOrder: InternalBrandOrder): InternalBrandOrder {
        logger.testAction { "Updating order ${brandOrder.token}" }
        val now = clock.currentTimeMillis()
        val timestampedOrder = brandOrder.copy(
            updatedAt = now,
            version = brandOrder.version?.let { it + 1 } ?: 2,
            items = brandOrder.items.map { item ->
                item.copy(
                    updatedAt = now,
                    version = (item.version ?: 1) + 1,
                )
            },
        )

        val removed = brandOrders.removeIf { it.token == brandOrder.token }
        require(removed) { "No order exists with token '${brandOrder.token}'" }
        brandOrders.add(timestampedOrder)
        return timestampedOrder
    }

    fun moveOrderToProcessing(brandOrder: InternalBrandOrder): InternalBrandOrder {
        return moveOrderToState(brandOrder, BrandOrder.State.PROCESSING)
    }

    fun moveOrderToInTransit(brandOrder: InternalBrandOrder): InternalBrandOrder {
        return moveOrderToState(brandOrder, BrandOrder.State.BRAND_CONTACTED)
    }

    fun moveOrderToDelivered(brandOrder: InternalBrandOrder): InternalBrandOrder {
        val deliveredItems = brandOrder.items.map { item ->
            item.copy(state = OrderItem.State.DELIVERED, version = (item.version ?: 1) + 1)
        }
        return moveOrderToState(brandOrder.copy(items = deliveredItems), BrandOrder.State.DELIVERED)
    }

    private fun moveOrderToState(
        brandOrder: InternalBrandOrder,
        state: BrandOrder.State,
    ): InternalBrandOrder {
        logger.testAction { "Moving order ${brandOrder.token} to $state" }
        return updateOrder(brandOrder.copy(state = state, version = brandOrder.version?.let { it + 1 } ?: 2))
    }

    fun unpublishProduct(requestedProductToken: String) {
        check(!transactor.inTransaction())
        require(requestedProductToken.isNotBlank())

        fakeCatalogsRPCServiceClient.InternalUnpublishProduct().executeBlocking(
            InternalUnpublishProductRequest(productToken = requestedProductToken),
        )
    }

    fun softDeleteProductByToken(productToken: Token<PRODUCT>) {
        check(!transactor.inTransaction())
        fakeCatalogsRPCServiceClient.DeleteProduct().executeBlocking(
            DeleteProductRequest(productToken = productToken.id),
        )
    }

    fun getAllProductsInState(lifecycleState: LifecycleState?, brandToken: Token<BRAND>): List<InternalProduct> {
        return getAllProducts(brandToken.id, includeDeleted = lifecycleState == LifecycleState.SOFT_DELETED)
            .filter { it.lifecycleState == lifecycleState }
    }

    fun fetchEntityEventPayload(request: FetchEntitiesRequest): FetchEntitiesResponse {
        return fakeCatalogsRPCServiceClient.InternalFetchEntityEventPayload().executeBlocking(request)
    }

    fun getAllProductOptionTokens(brandToken: Token<BRAND>): List<Token<PRODUCT_OPTION>> {
        return getAllProducts(brandToken.id).flatMap { product -> product.options.map { it.token!!.toToken<PRODUCT_OPTION>() } }
    }

    fun getAllProducts(
        requestedBrandToken: String,
        includeDeleted: Boolean = false,
    ): List<InternalProduct> {
        require(requestedBrandToken.isNotBlank()) { "brand token must not be blank" }
        val response = fakeCatalogsRPCServiceClient.InternalGetProductsForBrand().executeBlocking(
            InternalGetProductsForBrandRequest(brandToken = requestedBrandToken, includeDeleted = includeDeleted),
        )
        return response.products.map(::applyAvailableInventoryOverrides)
    }

    private fun applyAvailableInventoryOverrides(product: InternalProduct): InternalProduct {
        val updatedOptions = product.options.map { option ->
            if (fakeCatalogsInventoryStore.hasAvailableQuantity(option.token)) {
                option.copy(availableQuantity = fakeCatalogsInventoryStore.getAvailableQuantity(option.token))
            } else {
                option
            }
        }

        return if (updatedOptions == product.options) {
            product
        } else {
            product.copy(options = updatedOptions)
        }
    }

    fun internalCreateProduct(
        createInternalProductRequest: CreateInternalProductRequest,
    ): CreateInternalProductResponse {
        check(!transactor.inTransaction())

        productCreationRequests.add(createInternalProductRequest)

        if (productCreationApiFailureExceptionQueue.isNotEmpty()) {
            val exception = productCreationApiFailureExceptionQueue.removeAt(0)
            if (exception != null) {
                throw exception
            }
        }
        if (productCreationApiFailureException != null) throw productCreationApiFailureException!!
        if (productCreationNonApiFailureException != null) throw productCreationNonApiFailureException!!

        val productCreationFailureFromLambda = productCreationFailureByRequest(createInternalProductRequest)
        if (productCreationFailureFromLambda != null) throw productCreationFailureFromLambda

        val response = fakeCatalogsRPCServiceClient.InternalCreateProduct().executeBlocking(
            CatalogsInternalCreateProductRequest(
                product = createInternalProductRequest.product,
                brandToken = createInternalProductRequest.brandToken,
            ),
        )
        val createdToken = response.product!!.token!!

        val requestedTaxonomyTypeToken = createInternalProductRequest.product!!.taxonomyTypeToken
        if (requestedTaxonomyTypeToken != null) {
            productTokenToTaxonomyType[createdToken] = requestedTaxonomyTypeToken
        }

        val fetchResponse = fakeCatalogsRPCServiceClient.InternalGetProductsForBrand().executeBlocking(
            InternalGetProductsForBrandRequest(
                brandToken = createInternalProductRequest.brandToken,
                productTokens = listOf(createdToken),
                includeDeleted = true,
            ),
        )
        return CreateInternalProductResponse(product = fetchResponse.products.single())
    }

    fun updateProductPrices(
        productToken: Token<PRODUCT>,
        updateInternalProductPricesRequest: UpdateInternalProductPricesRequest,
    ): UpdateInternalProductPricesResponse {
        check(!transactor.inTransaction())
        if (productPriceUpdateApiFailureException != null) {
            throw productPriceUpdateApiFailureException!!
        }
        val response = fakeCatalogsRPCServiceClient.InternalUpdateProductOptionPrices().executeBlocking(
            InternalUpdateProductOptionPricesRequest(
                productToken = productToken.id,
                optionPrices = updateInternalProductPricesRequest.optionPrices.mapValues { (_, v) ->
                    InternalUpdateProductOptionPricesRequest.InternalProductOptionPricesUpdate(prices = v.prices)
                },
            ),
        )
        return UpdateInternalProductPricesResponse(product = response.product)
    }

    override fun importProductVideo(request: ImportProductVideoRequest): ImportProductVideoResponse {
        check(!transactor.inTransaction())
        productVideoImportRequests += request
        val failure = productVideoImportFailureByRequest(request)
        if (failure != null) {
            throw failure
        }
        return ImportProductVideoResponse(
            productVideoToken = "pv_${request.shopifyMediaId}",
        )
    }

    override fun doesTaxonomyTypeExist(
        requestedTaxonomyTypeToken: String,
    ): DoesTaxonomyTypeExistResponse {
        check(!transactor.inTransaction())
        return DoesTaxonomyTypeExistResponse(
            doesTaxonomyTypeExist = taxonomyTypeExistenceMap[requestedTaxonomyTypeToken],
        )
    }

    override fun getBrandOnboardingInformation(
        brandToken: Token<BRAND>,
    ): InternalGetBrandOnboardingInformationResponse {
        check(!transactor.inTransaction())
        val products = getAllProducts(brandToken.id, includeDeleted = false)
        return InternalGetBrandOnboardingInformationResponse(
            hasNonDeletedProducts = products.any { it.lifecycleState != LifecycleState.SOFT_DELETED },
            active = true,
            isShopPreviewed = true,
        )
    }

    override fun getBrandInfo(brandToken: Token<BRAND>): InternalGetBrandInfoResponse {
        check(!transactor.inTransaction())
        return InternalGetBrandInfoResponse(
            userToken = DEFAULT_USER_TOKEN.id,
            primaryCategory = brandPrimaryCategory,
            shopCurrency = DEFAULT_CURRENCY.name,
            ownerUserEmailAddress = DEFAULT_USER_EMAIL,
            basedIn = DEFAULT_BRAND_BASED_IN,
        )
    }

    private val updateShipmentsFromShopifyFulfillmentsCalls =
        mutableListOf<Pair<Token<BRAND_ORDER>, List<InternalShipment>>>()

    override fun updateShipmentsFromShopifyFulfillments(
        brandOrderToken: Token<BRAND_ORDER>,
        shipments: List<InternalShipment>,
        resolveShippingCost: Boolean,
    ): InternalUpdateShipmentsFromShopifyFulfillmentsResponse {
        check(!transactor.inTransaction())
        if (updateShipmentsFromShopifyFulfillmentsApiFailureException != null) {
            throw updateShipmentsFromShopifyFulfillmentsApiFailureException!!
        }
        updateShipmentsFromShopifyFulfillmentsCalls.add(brandOrderToken to shipments)
        lastShippingCostSyncRequest = InternalUpdateShipmentsFromShopifyFulfillmentsRequest(
            shipments = shipments,
            resolveShippingCost = resolveShippingCost,
        )

        // Update the brand order's shipments field to match the real implementation
        val brandOrder = brandOrders
            .firstOrNull { it.token == brandOrderToken.id }
            ?: throw EntityNotFoundException("Not found brand order: $brandOrderToken")

        if (updateShipmentsFromShopifyFulfillmentsResponse.skipped != true) {
            val updatedBrandOrder = brandOrder.copy(shipments = shipments)
            updateOrder(updatedBrandOrder)
        }

        return updateShipmentsFromShopifyFulfillmentsResponse
    }

    fun getUpdateShipmentsFromShopifyFulfillmentsCalls(): List<Pair<Token<BRAND_ORDER>, List<InternalShipment>>> {
        return updateShipmentsFromShopifyFulfillmentsCalls.toList()
    }

    fun clearUpdateShipmentsFromShopifyFulfillmentsCalls() {
        updateShipmentsFromShopifyFulfillmentsCalls.clear()
    }

    private val upsertShipmentsFromManualSubmissionCalls =
        mutableListOf<Pair<Token<BRAND_ORDER>, List<InternalManualSubmissionShipment>>>()

    override fun upsertShipmentsFromManualSubmission(
        brandOrderToken: Token<BRAND_ORDER>,
        shipments: List<InternalManualSubmissionShipment>,
    ): InternalCreateShipmentsFromManualSubmissionResponse {
        check(!transactor.inTransaction())
        if (upsertShipmentsFromManualSubmissionApiFailureException != null) {
            throw upsertShipmentsFromManualSubmissionApiFailureException!!
        }
        upsertShipmentsFromManualSubmissionCalls.add(brandOrderToken to shipments)
        return InternalCreateShipmentsFromManualSubmissionResponse()
    }

    fun getUpsertShipmentsFromManualSubmissionCalls(): List<Pair<Token<BRAND_ORDER>, List<InternalManualSubmissionShipment>>> {
        return upsertShipmentsFromManualSubmissionCalls.toList()
    }

    fun clearUpsertShipmentsFromManualSubmissionCalls() {
        upsertShipmentsFromManualSubmissionCalls.clear()
    }

    fun updateProduct(
        updateProductRequest: UpdateProductRequest,
    ): UpdateProductResponse {
        // Capture the request for test assertions
        lastUpdateProductRequest = updateProductRequest

        // Check the queue first, similar to createProduct
        if (productUpdateApiFailureExceptionQueue.isNotEmpty()) {
            val exception = productUpdateApiFailureExceptionQueue.removeAt(0)
            if (exception != null) {
                throw exception
            }
        }

        val response = fakeCatalogsRPCServiceClient.UpdateProduct().executeBlocking(updateProductRequest)
        if (productUpdateApiFailureAfterApplyExceptionQueue.isNotEmpty()) {
            val exception = productUpdateApiFailureAfterApplyExceptionQueue.removeAt(0)
            if (exception != null) {
                throw exception
            }
        }

        return response
    }

    fun getAllAvailableInventoryCounts(brandToken: Token<BRAND>): Map<String?, Long?> {
        return getAllProducts(brandToken.id)
            .flatMap { product ->
                product.options.map { option -> option.token to option.availableQuantity }
            }
            .toMap()
    }

    fun returnImageCreationResponseForUrl(
        imageUrl: String,
        response: CreateImageResponse,
        repeatedTimes: Int,
    ) {
        requestedImageCreationResponses[imageUrl] = repeatedTimes to response
    }

    override fun createImage(createImageRequest: CreateImageRequest): CreateImageResponse {
        check(!transactor.inTransaction())
        require(createImageRequest.imageUrl!!.isNotBlank())
        require(createImageRequest.idempotenceToken!!.isNotBlank())
        require(createImageRequest.brandToken!!.isNotBlank())
        logger.testInfo { "Creating image in Faire: $createImageRequest" }

        val imageUrl = createImageRequest.imageUrl!!
        val idempotenceToken = createImageRequest.idempotenceToken!!

        val requestedResponse = requestedImageCreationResponses[imageUrl]
        if (requestedResponse != null && requestedResponse.first > 0) {
            requestedImageCreationResponses[imageUrl] = requestedResponse.first - 1 to requestedResponse.second
            return requestedResponse.second
        }

        val cached = previousImageCreationResponses[idempotenceToken]
        if (cached != null) return cached

        val imageEvent = serviceEventFixture.createImageEvent(
            Image(
                token = Token.generate<IMAGE>().id,
                url = imageUrl,
                sequence = createImageRequest.sequence,
                type = createImageRequest.type,
            ),
        )
        val response = CreateImageResponse(success = true, image = imageEvent.toImage())
        previousImageCreationResponses[idempotenceToken] = response
        return response
    }

    fun getLastUpdateProductRequest(): UpdateProductRequest? {
        return lastUpdateProductRequest
    }

    fun clearLastUpdateProductRequest() {
        lastUpdateProductRequest = null
    }

    fun addExistenceOfTaxonomyTypeToMap(taxonomyTypeToken: String) {
        taxonomyTypeExistenceMap[taxonomyTypeToken] = true
    }

    fun getProductTaxonomyType(productToken: String): String? {
        return productTokenToTaxonomyType[productToken]
    }

    fun getProductCreationRequests(): List<CreateInternalProductRequest> {
        return productCreationRequests.toList()
    }

    private inline fun <reified T : TokenType> validatedTokenString(token: String?, type: T): String {
        return if (token == null) {
            Token.generate<T>().id
        } else {
            require(token.isValidTokenOf(type)) { "'$token' is not a valid $type token" }
            val validatedToken = Token.of<T>(token, type).id
            require(validatedToken == token) { "validated token '$validatedToken' differs from input token '$token'" }
            return validatedToken
        }
    }

    companion object {
        val DEFAULT_USER_TOKEN = "u_defaultusertoken".toToken<USER>()
        const val DEFAULT_USER_EMAIL = "test@faire.com"
        val DEFAULT_BRAND_BASED_IN = Country.USA.iso3166alpha3
    }

    private data class BrandOrderCursor(
        val requestedPage: Int,
        val requestedLimit: Int,
        val createdAtMin: DateTime?,
        val updatedAtMin: DateTime?,
        val brandContactedAtMin: DateTime?,
    ) {

        fun toCursorString(): String {
            return "$requestedPage,$requestedLimit,${createdAtMin?.toIso8601() ?: ""}," +
                "${updatedAtMin?.toIso8601() ?: ""},${brandContactedAtMin?.toIso8601() ?: ""}"
        }

        fun nextCursor(): BrandOrderCursor = copy(requestedPage = requestedPage + 1)

        companion object {
            fun fromString(inputString: String): BrandOrderCursor {
                val split = inputString.split(",")
                return BrandOrderCursor(
                    requestedPage = split[0].toInt(),
                    requestedLimit = split[1].toInt(),
                    createdAtMin = split[2].nullIfEmpty()?.toDateTimeFromIso8601OrThrow(),
                    updatedAtMin = split[3].nullIfEmpty()?.toDateTimeFromIso8601OrThrow(),
                    brandContactedAtMin = split[4].nullIfEmpty()?.toDateTimeFromIso8601OrThrow(),
                )
            }
        }
    }
}

private fun <T> Sequence<T>.getPage(currentPage: Int, pageSize: Int): List<T> {
    return this.drop((currentPage - 1) * pageSize).take(pageSize).toList()
}
