package com.faire.fulfillment.events

import com.faire.address.Country
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.shipping.fulfillment.jobs.FulfillmentCreateOrUpdateProductJob
import com.faire.shipping.fulfillment.service.FulfillmentProductService
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val BRAND_TOKEN = Token.generate<BRAND>()
private val BRAND_TOKEN_2 = Token.generate<BRAND>()
private val PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val PRODUCT_TOKEN_2 = Token.generate<PRODUCT>()

private fun productEvent(
    productToken: Token<PRODUCT>,
    brandToken: Token<BRAND>,
): ProductEvent = ProductEvent(
    token = productToken,
    brandToken = brandToken,
    version = 1L,
    name = "Test product",
    description = "Test description",
    madeInCountry = Country.USA,
    state = Product.State.FOR_SALE,
    lifecycleState = Product.LifecycleState.PUBLISHED,
    unitMultiplier = 10L,
    minOrderQuantity = 10L,
    perStyleMinOrderQuantity = 1L,
    score = 0L,
    preorderable = false,
    merchandisingType = Product.MerchandisingType.REGULAR,
    createdAt = DateTime(),
    images = listOf(),
    options = listOf(),
    customizations = listOf(),
    testerPrices = listOf(),
    bestImage = null,
    makerBestSeller = false,
    taxonomyTypeToken = null,
    machineTranslatedEnglishName = null,
    machineTranslatedEnglishDescription = null,
    hasActiveCustomizations = false,
    firstPurchasableAt = null,
    backorderedUntilDate = null,
    expectedShipDate = null,
    expectedShipWindowDays = null,
    allowSalesWhenOutOfStock = false,
    nonReturnableReason = null,
    custom = false,
    extraDataForCatalogSync = null,
)

private val PRODUCT_EVENT = productEvent(PRODUCT_TOKEN, BRAND_TOKEN)

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ProductEventConsumerUnitTest {
    private val fulfillmentProductService = mockk<FulfillmentProductService>()
    private val fulfillmentSyncSettingsService = mockk<FulfillmentSyncSettingsService>()
    private val jobPublisher = mockk<JobPublisher>(relaxed = true)

    private val consumer = ProductEventConsumer(
        fulfillmentProductUpdateService = fulfillmentProductService,
        fulfillmentSyncSettingsService = fulfillmentSyncSettingsService,
        jobPublisher = jobPublisher,
    )

    @BeforeEach
    fun setUp() {
        every {
            fulfillmentProductService.filterFulfilledByFaireBrandsWithActiveIntegration(any())
        } returns setOf(BRAND_TOKEN)
        every {
            fulfillmentSyncSettingsService.filterBrandsWithConfigEnabled(any(), any(), any())
        } returns setOf(BRAND_TOKEN)
    }

    @Test
    fun `publishes a create-or-update job for each product event from an FBF brand`() {
        consumer.consumeBatch(listOf(PRODUCT_EVENT))

        verify(exactly = 1) {
            jobPublisher.publishInBatch(
                match<List<FulfillmentCreateOrUpdateProductJob>> { jobs ->
                    jobs.size == 1 &&
                        jobs.single().brandToken == BRAND_TOKEN &&
                        jobs.single().productToken == PRODUCT_TOKEN
                },
            )
        }
    }

    @Test
    fun `publishes collected jobs once across multiple brands`() {
        every {
            fulfillmentProductService.filterFulfilledByFaireBrandsWithActiveIntegration(any())
        } answers { firstArg<Set<Token<BRAND>>>() }
        every {
            fulfillmentSyncSettingsService.filterBrandsWithConfigEnabled(any(), any(), any())
        } answers { firstArg<Set<Token<BRAND>>>() }

        consumer.consumeBatch(
            listOf(
                productEvent(PRODUCT_TOKEN, BRAND_TOKEN),
                productEvent(PRODUCT_TOKEN_2, BRAND_TOKEN_2),
            ),
        )

        verify(exactly = 1) {
            jobPublisher.publishInBatch(
                match<List<FulfillmentCreateOrUpdateProductJob>> { jobs ->
                    jobs.mapToSet { it.productToken } == setOf(PRODUCT_TOKEN, PRODUCT_TOKEN_2)
                },
            )
        }
    }

    @Test
    fun `skips publishing jobs when PRODUCT_SYNC is disabled for the brand`() {
        every {
            fulfillmentSyncSettingsService.filterBrandsWithConfigEnabled(any(), any(), any())
        } returns setOf()

        consumer.consumeBatch(listOf(PRODUCT_EVENT))

        verify(exactly = 0) { jobPublisher.publishInBatch(any<List<FulfillmentCreateOrUpdateProductJob>>()) }
    }

    @Test
    fun `skips publishing jobs when the brand is not Fulfilled-by-Faire`() {
        every {
            fulfillmentProductService.filterFulfilledByFaireBrandsWithActiveIntegration(any())
        } returns setOf()
        every {
            fulfillmentSyncSettingsService.filterBrandsWithConfigEnabled(any(), any(), any())
        } returns setOf()

        consumer.consumeBatch(listOf(PRODUCT_EVENT))

        verify(exactly = 0) { jobPublisher.publishInBatch(any<List<FulfillmentCreateOrUpdateProductJob>>()) }
    }
}
