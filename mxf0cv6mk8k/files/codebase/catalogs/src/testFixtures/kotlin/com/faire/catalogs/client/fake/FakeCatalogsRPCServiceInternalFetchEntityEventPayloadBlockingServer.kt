package com.faire.catalogs.client.fake

import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.getProductOptionsByProduct
import com.faire.catalogs.products.inventory.InventoryLocationEvent
import com.faire.catalogs.products.singleProductOptionOrNull
import com.faire.catalogs.products.singleProductOrNull
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.mapToSet
import com.faire.common.test.ResettableFake
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.eventStreamName
import com.faire.core.time.Clock
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.measurements.Measurements
import com.faire.retailers.internal_service.EntitiesResponse
import com.faire.retailers.internal_service.FetchEntitiesRequest
import com.faire.retailers.internal_service.FetchEntitiesResponse
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import com.faire.common.proto.Token as TokenProto

@Singleton
class FakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("CatalogRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val gson: Gson,
    private val clock: Clock,
) : CatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer,
    ResettableFake {

    private val overriddenProductEvents = mutableMapOf<Token<PRODUCT>, ProductEvent>()
    private val overriddenProductOptionEvents = mutableMapOf<Token<PRODUCT_OPTION>, ProductOptionEvent>()
    private val inventoryLocationEvents = mutableListOf<InventoryLocationEvent>()

    override fun reset() {
        overriddenProductEvents.clear()
        overriddenProductOptionEvents.clear()
        inventoryLocationEvents.clear()
    }

    override fun InternalFetchEntityEventPayload(request: FetchEntitiesRequest): FetchEntitiesResponse {
        requestRecorder.recordRequestAndThrowIfSet(CatalogsRPCServiceClient::InternalFetchEntityEventPayload, request)

        val entities = request.entitiesData.flatMap { fetchEntitiesData ->
            fetchEntitiesData.fetchRelatedEntitiesType.flatMap { fetchRelatedEntitiesType ->
                when (fetchRelatedEntitiesType) {
                    TokenProto.Type.PRODUCT ->
                        listOfNotNull(getProductEventPayload(fetchEntitiesData.token!!.toToken()))
                    TokenProto.Type.PRODUCT_OPTION -> when (TokenType.from(fetchEntitiesData.token)) {
                        PRODUCT -> getProductOptionEventPayloadsForProduct(fetchEntitiesData.token!!.toToken())
                        PRODUCT_OPTION ->
                            listOfNotNull(getProductOptionEventPayload(fetchEntitiesData.token!!.toToken()))
                        else -> listOf()
                    }
                    TokenProto.Type.INVENTORY_LOCATION ->
                        getInventoryLocationEventPayloadsForBrand(fetchEntitiesData.token!!.toToken())
                    else -> listOf()
                }
            }
        }
        return FetchEntitiesResponse(entities = entities)
    }

    fun getProductEventPayload(token: Token<PRODUCT>): EntitiesResponse? {
        val productEvent = serviceEventFixture.singleProductOrNull(token)
            ?: overriddenProductEvents[token]
        if (productEvent == null) return null
        return EntitiesResponse(
            entityStreamName = eventStreamName(ProductEvent::class.java).streamName,
            entityJson = gson.toJson(productEvent),
        )
    }

    fun addProductEventPayload(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
    ): ProductEvent {
        val productEvent = ProductEvent(
            brandToken = brandToken,
            token = productToken,
            createdAt = clock.currentDateTime(),
            version = 0L,
            name = "Product $brandToken $productToken",
            lifecycleState = LifecycleState.DRAFT,
            state = Product.State.NOT_FOR_SALE,
            preorderable = false,
            custom = false,
            score = 0L,
            makerBestSeller = false,
            taxonomyTypeToken = null,
            description = null,
            machineTranslatedEnglishName = "Name",
            machineTranslatedEnglishDescription = "Description",
            madeInCountry = null,
            hasActiveCustomizations = false,
            firstPurchasableAt = null,
            backorderedUntilDate = null,
            expectedShipDate = null,
            expectedShipWindowDays = null,
            minOrderQuantity = 0,
            perStyleMinOrderQuantity = 0,
            unitMultiplier = 1,
            allowSalesWhenOutOfStock = false,
            customizations = listOf(),
            testerPrices = listOf(),

            nonReturnableReason = null,
            images = listOf(),
            bestImage = null,
            merchandisingType = Product.MerchandisingType.REGULAR,
            extraDataForCatalogSync = ProductEvent.ExtraDataForCatalogSync(),
        )
        addProductEventPayload(productEvent)
        return productEvent
    }

    fun addProductEventPayload(event: ProductEvent) {
        overriddenProductEvents[event.token] = event
    }

    fun getProductOptionEventPayload(token: Token<PRODUCT_OPTION>): EntitiesResponse? {
        val productOptionEvent = serviceEventFixture.singleProductOptionOrNull(token)
            ?: overriddenProductOptionEvents[token]
        if (productOptionEvent == null) return null
        return EntitiesResponse(
            entityStreamName = eventStreamName(ProductOptionEvent::class.java).streamName,
            entityJson = gson.toJson(productOptionEvent),
        )
    }

    fun addProductOptionEventPayload(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        token: Token<PRODUCT_OPTION>,
    ): ProductOptionEvent {
        val optionEvent = ProductOptionEvent(
            brandToken = brandToken,
            productToken = productToken,
            token = token,
            version = 0L,
            name = "ProductOption $brandToken $productToken $token",
            lifecycleState = LifecycleState.DRAFT,
            state = Product.State.NOT_FOR_SALE,
            images = listOf(),
            bestImage = null,
            extraDataForCatalogSync = ProductOptionEvent.ExtraDataForCatalogSync(
                // todo(felipe.oliveira): remove this field after the PR that adds it to the top-level
                // ProductOptionEvent is deployed across all services.
                physicalMeasurements = Measurements(),
                createdAt = clock.currentDateTime(),
                brandAvailability = Product.BrandAvailability.OUT_OF_STOCK,
            ),
            brandCode = null,
            globalTradeItemNumber = null,
            wholesalePriceCents = 100_00L,
            retailPriceCents = 200_00L,
            prices = listOf(),
            orderabilityType = null,
            expectedShipDate = null,
            expectedShipWindowDays = null,
            variationFieldsByLocale = mapOf(),
            hasTesters = false,
            soldInPrePacks = false,
            tariffCode = null,
            predictedTariffCode = null,
            sizeIndex = null,
            productVariations = listOf(),
            deletedPrices = listOf(),
            brandAvailability = Product.BrandAvailability.OUT_OF_STOCK,
        )
        addProductOptionEventPayload(optionEvent)
        return optionEvent
    }

    fun addProductOptionEventPayload(
        event: ProductOptionEvent,
    ) {
        overriddenProductOptionEvents.put(event.token, event)
    }

    fun addInventoryLocationEventPayload(event: InventoryLocationEvent) {
        inventoryLocationEvents.add(event)
    }

    fun clearEventPayloads() {
        overriddenProductEvents.clear()
        overriddenProductOptionEvents.clear()
        inventoryLocationEvents.clear()
    }

    private fun getInventoryLocationEventPayloadsForBrand(brandToken: Token<BRAND>): List<EntitiesResponse> {
        val entityStreamName = eventStreamName(InventoryLocationEvent::class.java).streamName
        return inventoryLocationEvents
            .filter { it.brandToken == brandToken }
            .map { EntitiesResponse(entityStreamName = entityStreamName, entityJson = gson.toJson(it)) }
    }

    private fun getProductOptionEventPayloadsForProduct(
        productToken: Token<PRODUCT>,
    ): List<EntitiesResponse> {
        val productOptionTokens = (
            serviceEventFixture.getProductOptionsByProduct(productToken) +
                overriddenProductOptionEvents.values.filter { it.productToken == productToken }
            ).mapToSet { it.token }
        return productOptionTokens.mapNotNull(::getProductOptionEventPayload)
    }
}
