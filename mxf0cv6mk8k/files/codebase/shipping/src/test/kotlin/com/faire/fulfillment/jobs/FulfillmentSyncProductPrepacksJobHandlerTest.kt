package com.faire.fulfillment.jobs

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.GetPrepacksRequest
import com.faire.catalogs.proto.GetPrepacksResponse
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesRequest
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesResponse
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.catalogs.proto.ListProductsResponse
import com.faire.cluster.lock.GlobalLock
import com.faire.common.RealRandoms
import com.faire.common.TestRandoms
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.KSessionCall
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollectionItem
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncProductPrepacksJob
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.service.FulfillmentCreatePrepackProductRequest
import com.faire.shipping.fulfillment.service.FulfillmentPrepackProductResponse
import com.faire.shipping.fulfillment.service.FulfillmentSyncOptionStateFetcher
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

private const val PRODUCT_NAME = "Gingham Lounge Shorts"
private const val SHARED_VARIATION_LABEL = "Red"
private const val SHARED_SKU = "GLS-RED"
private const val OPTION_S_QUANTITY = 2L
private const val OPTION_M_QUANTITY = 4L
private const val AUTH_HEADER = "Bearer test-token"
private const val VENDOR_PRODUCT_ID = "1001"
private const val VENDOR_INVENTORY_ID = "2001"

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncProductPrepacksJobHandlerTest {
    private val globalLock = mockk<GlobalLock>(relaxed = true)
    private val transactor = mockk<Transactor>()
    private val writeSession = mockk<WriteSession>(relaxed = true)
    private val dbFulfillmentProductVendorMatchesFactory = DbFulfillmentProductVendorMatches.Factory()
    private val fulfillmentVendorClient = mockk<FulfillmentVendorClient>()
    private val fulfillmentSyncSettingsService = mockk<FulfillmentSyncSettingsService>()
    private val catalogsServiceClient = mockk<CatalogsServiceClient>()
    private val clock = TestClock()
    private val randoms = TestRandoms.create(RealRandoms())

    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val optionS = Token.generate<PRODUCT_OPTION>()
    private val optionM = Token.generate<PRODUCT_OPTION>()
    private val expectedPublishedPrepackRecipe = PrepackRecipe(
        mapOf(
            optionS to OPTION_S_QUANTITY,
            optionM to OPTION_M_QUANTITY,
        ),
    )

    private val createdPrepackRequests = mutableListOf<FulfillmentCreatePrepackProductRequest>()
    private var getPrepacksCallCount = 0
    private var capturedLockName: String? = null

    private lateinit var handler: FulfillmentSyncProductPrepacksJobHandler

    @BeforeEach
    fun setUp() {
        mockkObject(FulfillmentProductVendorMatchesQueries)
        createdPrepackRequests.clear()
        getPrepacksCallCount = 0
        capturedLockName = null

        every { transactor.callPrimary(any(), any<KSessionCall<Any?>>()) } answers {
            secondArg<KSessionCall<Any?>>().invoke(writeSession)
        }
        every { writeSession.save(any<DbFulfillmentProductVendorMatches>()) } answers { firstArg() }
        every {
            fulfillmentSyncSettingsService.isConfigEnabled(
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = any(),
            )
        } returns true
        every {
            globalLock.tryRunWithLock<Any?>(any(), any(), any(), any(), any(), any())
        } answers {
            capturedLockName = firstArg()
            GlobalLock.RunResult.Executed(lastArg<() -> Any?>().invoke(), 0)
        }
        every {
            catalogsServiceClient.listProducts(any<ListProductsRequest>())
        } returns ListProductsResponse(products = listOf(buildProduct()))
        every {
            catalogsServiceClient.getPrepacks(any<GetPrepacksRequest>())
        } answers {
            getPrepacksCallCount++
            GetPrepacksResponse(prepacks = listOf(buildPublishedPrepack()))
        }
        every {
            catalogsServiceClient.getProductOptionFulfillmentStrategies(
                any<GetProductOptionFulfillmentStrategiesRequest>(),
            )
        } returns GetProductOptionFulfillmentStrategiesResponse(
            fulfillmentStrategies = listOf(optionS, optionM).map { optionToken ->
                GetProductOptionFulfillmentStrategiesResponse.ProductOptionFulfillmentStrategyEntry(
                    productOptionToken = optionToken.id,
                    fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                )
            },
        )
        stubExistingPrepackMatches(writeSession)
        every { fulfillmentVendorClient.resolveAuthorization(brandToken) } returns AUTH_HEADER
        every {
            fulfillmentVendorClient.createVendorPrepackProduct(
                brandToken = brandToken,
                prepack = any(),
                authorization = AUTH_HEADER,
            )
        } answers {
            val request = secondArg<FulfillmentCreatePrepackProductRequest>()
            createdPrepackRequests.add(request)
            FulfillmentPrepackProductResponse(
                vendorMatchToken = request.vendorMatchToken,
                vendorProductId = VENDOR_PRODUCT_ID,
                vendorInventoryId = VENDOR_INVENTORY_ID,
                name = PRODUCT_NAME,
                sku = "pack-${request.vendorMatchToken.id}",
                createdAt = clock.currentDateTime(),
                updatedAt = clock.currentDateTime(),
            )
        }

        handler = FulfillmentSyncProductPrepacksJobHandler(
            globalLock = globalLock,
            transactor = transactor,
            fulfillmentVendorClient = fulfillmentVendorClient,
            fulfillmentSyncSettingsService = fulfillmentSyncSettingsService,
            fulfillmentSyncOptionStateFetcher = FulfillmentSyncOptionStateFetcher(catalogsServiceClient),
            catalogsServiceClient = catalogsServiceClient,
            clock = clock,
            randoms = randoms,
        )
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(FulfillmentProductVendorMatchesQueries)
    }

    @ParameterizedTest
    @EnumSource(value = FulfillmentConfigType::class, names = ["PRODUCT_SYNC", "PREPACK_SYNC"])
    fun `skips when required sync config is disabled`(configType: FulfillmentConfigType) {
        every {
            fulfillmentSyncSettingsService.isConfigEnabled(
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = configType,
            )
        } returns false

        val result = handler.handle(FulfillmentSyncProductPrepacksJob(brandToken, productToken))

        assertSucceededWithoutRetry(result)
        assertThat(createdPrepackRequests).isEmpty()
    }

    @Test
    fun `retries later when product sync lock is held`() {
        every {
            globalLock.tryRunWithLock<Any?>(any(), any(), any(), any(), any(), any())
        } returns GlobalLock.RunResult.CouldNotLock(0)

        val result = handler.handle(FulfillmentSyncProductPrepacksJob(brandToken, productToken))

        assertThat(result.retry).isTrue()
        assertThat(createdPrepackRequests).isEmpty()
    }

    @Test
    fun `skips without fetching prepacks when parent product is not found`() {
        every {
            catalogsServiceClient.listProducts(any<ListProductsRequest>())
        } returns ListProductsResponse(products = listOf())

        val result = handler.handle(FulfillmentSyncProductPrepacksJob(brandToken, productToken))

        assertSucceededWithoutRetry(result)
        assertThat(getPrepacksCallCount).isEqualTo(0)
        assertThat(createdPrepackRequests).isEmpty()
    }

    @Test
    fun `creates new prepack product in ShipBob using product sync lock`() {
        val result = handler.handle(FulfillmentSyncProductPrepacksJob(brandToken, productToken))

        assertSucceededWithoutRetry(result)
        assertThat(capturedLockName).isEqualTo("fulfillment-product-sync-${productToken.id}")
        val created = createdPrepackRequests.single()
        with(created) {
            assertThat(this.productToken).isEqualTo(productToken)
            assertThat(productName).isEqualTo(PRODUCT_NAME)
            assertThat(sharedVariationLabel).isEqualTo(SHARED_VARIATION_LABEL)
            assertThat(sharedSku).isEqualTo(SHARED_SKU)
            assertThat(prepackRecipe).isEqualTo(expectedPublishedPrepackRecipe)
        }
    }

    @Test
    fun `skips syncing when two published prepacks share an option`() {
        val overlappingPrepack = ProductCollection(
            token = "pc_second",
            name = "Large Pack",
            state = ProductCollection.State.PUBLISHED,
            type = ProductCollection.Type.PREPACK,
            items = listOf(ProductCollectionItem(productOptionToken = optionS.id, quantity = 4L, ordering = 1)),
        )
        every {
            catalogsServiceClient.getPrepacks(any<GetPrepacksRequest>())
        } returns GetPrepacksResponse(prepacks = listOf(buildPublishedPrepack(), overlappingPrepack))

        val result = handler.handle(FulfillmentSyncProductPrepacksJob(brandToken, productToken))

        assertSucceededWithoutRetry(result)
        assertThat(createdPrepackRequests).isEmpty()
    }

    @Test
    fun `skips invalid prepack while still syncing valid prepacks and preserving existing invalid match`() {
        val deletedOption = Token.generate<PRODUCT_OPTION>()
        val productWithDeletedOption = buildProduct().copy(
            options = buildProduct().options + ProductOption(
                token = deletedOption.id,
                brandCode = SHARED_SKU,
                lifecycleState = Product.LifecycleState.SOFT_DELETED,
            ),
        )
        val invalidRecipe = PrepackRecipe(mapOf(deletedOption to 2L))
        val invalidPrepack = ProductCollection(
            token = "pc_invalid",
            name = "Invalid Pack",
            state = ProductCollection.State.PUBLISHED,
            type = ProductCollection.Type.PREPACK,
            items = listOf(ProductCollectionItem(productOptionToken = deletedOption.id, quantity = 2L, ordering = 1)),
        )
        val dbExistingInvalidMatch = buildPrepackMatch(session = writeSession, recipe = invalidRecipe)
        stubExistingPrepackMatches(writeSession, listOf(dbExistingInvalidMatch))
        every {
            catalogsServiceClient.listProducts(any<ListProductsRequest>())
        } returns ListProductsResponse(products = listOf(productWithDeletedOption))
        every {
            catalogsServiceClient.getPrepacks(any<GetPrepacksRequest>())
        } returns GetPrepacksResponse(prepacks = listOf(buildPublishedPrepack(), invalidPrepack))

        val result = handler.handle(FulfillmentSyncProductPrepacksJob(brandToken, productToken))

        assertSucceededWithoutRetry(result)
        assertThat(createdPrepackRequests.single().prepackRecipe).isEqualTo(expectedPublishedPrepackRecipe)
        assertThat(dbExistingInvalidMatch.isDeleted).isFalse()
    }

    @Test
    fun `defers retry when ShipBob rate limits prepack creation`() {
        val rateLimited = FulfillmentVendorClientException.RateLimited()
        every {
            fulfillmentVendorClient.createVendorPrepackProduct(
                brandToken = brandToken,
                prepack = any(),
                authorization = AUTH_HEADER,
            )
        } throws rateLimited

        val result = handler.handle(FulfillmentSyncProductPrepacksJob(brandToken, productToken))

        RateLimitedRetryAssertions.assertRateLimitedRetry(
            result = result,
            expectedCause = rateLimited,
        )
    }

    @Test
    fun `soft-deletes retired prepack when no published prepacks remain`() {
        val dbRetiredMatch = buildPrepackMatch(session = writeSession, recipe = expectedPublishedPrepackRecipe)
        stubExistingPrepackMatches(writeSession, listOf(dbRetiredMatch))
        every {
            catalogsServiceClient.getPrepacks(any<GetPrepacksRequest>())
        } returns GetPrepacksResponse(prepacks = listOf())

        val result = handler.handle(FulfillmentSyncProductPrepacksJob(brandToken, productToken))

        assertSucceededWithoutRetry(result)
        assertThat(dbRetiredMatch.isDeleted).isTrue()
        assertThat(createdPrepackRequests).isEmpty()
    }

    @Test
    fun `restores soft-deleted matching prepack without calling ShipBob`() {
        val dbDeletedMatch = buildPrepackMatch(
            session = writeSession,
            recipe = expectedPublishedPrepackRecipe,
            syncedAt = clock.currentDateTime().minusDays(2),
            isDeleted = true,
        )
        stubExistingPrepackMatches(writeSession, listOf(dbDeletedMatch))

        val result = handler.handle(FulfillmentSyncProductPrepacksJob(brandToken, productToken))

        assertSucceededWithoutRetry(result)
        assertThat(createdPrepackRequests).isEmpty()
        with(dbDeletedMatch) {
            assertThat(isDeleted).isFalse()
            assertThat(lastSyncedAt).isEqualTo(clock.currentDateTime())
        }
    }

    private fun stubExistingPrepackMatches(
        session: WriteSession,
        dbMatches: List<DbFulfillmentProductVendorMatches> = listOf(),
    ) {
        every {
            FulfillmentProductVendorMatchesQueries.findPrepackMatchesByProductTokens(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productTokens = listOf(productToken),
                includeDeleted = true,
            )
        } returns dbMatches
    }

    private fun buildPrepackMatch(
        session: WriteSession,
        recipe: PrepackRecipe,
        syncedAt: DateTime = clock.currentDateTime().minusDays(1),
        isDeleted: Boolean = false,
    ): DbFulfillmentProductVendorMatches {
        val dbMatch = dbFulfillmentProductVendorMatchesFactory.create(
            session = session,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            productToken = productToken,
            productOptionToken = null,
            vendorProductId = VENDOR_PRODUCT_ID,
            vendorInventoryId = VENDOR_INVENTORY_ID,
            syncedAt = syncedAt,
            prepackRecipe = recipe,
        )
        if (isDeleted) {
            dbMatch.softDeletePrepack()
        }
        return dbMatch
    }

    private fun buildProduct(): Product = Product(
        token = productToken.id,
        name = PRODUCT_NAME,
        lifecycleState = Product.LifecycleState.PUBLISHED,
        options = listOf(
            buildProductOption(optionS, "S"),
            buildProductOption(optionM, "M"),
        ),
    )

    private fun buildProductOption(token: Token<PRODUCT_OPTION>, size: String): ProductOption = ProductOption(
        token = token.id,
        brandCode = SHARED_SKU,
        tariffCode = "6104.62",
        lifecycleState = Product.LifecycleState.PUBLISHED,
        variations = listOf(
            ProductVariation(name = "Color", value_ = SHARED_VARIATION_LABEL, type = ProductVariationType.COLOR),
            ProductVariation(name = "Size", value_ = size, type = ProductVariationType.SIZE),
        ),
        prices = listOf(
            ProductOption.Price(
                geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                wholesalePrice = FaireMoney(amountCents = 1000L),
            ),
        ),
    )

    private fun buildPublishedPrepack(): ProductCollection = ProductCollection(
        token = "pc_published",
        state = ProductCollection.State.PUBLISHED,
        type = ProductCollection.Type.PREPACK,
        items = listOf(
            ProductCollectionItem(productOptionToken = optionS.id, quantity = OPTION_S_QUANTITY, ordering = 1),
            ProductCollectionItem(productOptionToken = optionM.id, quantity = OPTION_M_QUANTITY, ordering = 2),
        ),
    )

    private fun assertSucceededWithoutRetry(result: JobRun) {
        with(result) {
            assertThat(succeeded).isTrue()
            assertThat(retry).isFalse()
        }
    }
}
