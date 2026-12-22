package com.faire.fulfillment.events

import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PREPACK_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductCollection
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncProductPrepacksJob
import com.faire.shipping.fulfillment.service.FulfillmentProductService
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val BRAND_TOKEN = Token.generate<BRAND>()
private val BRAND_TOKEN_2 = Token.generate<BRAND>()
private val PREPACK_TOKEN = Token.generate<PREPACK>()
private val PREPACK_TOKEN_2 = Token.generate<PREPACK>()
private val PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val PRODUCT_TOKEN_2 = Token.generate<PRODUCT>()

private fun prepackItem(productToken: Token<PRODUCT>): ProductCollectionEvent.Item =
    ProductCollectionEvent.Item(
        token = Token.generate<PREPACK_ITEM>(),
        productOptionToken = Token.generate<PRODUCT_OPTION>(),
        productToken = productToken,
        quantity = 2L,
    )

private fun productCollectionEvent(
    token: Token<PREPACK> = PREPACK_TOKEN,
    brandToken: Token<BRAND> = BRAND_TOKEN,
    version: Long = 1L,
    state: ProductCollection.State = ProductCollection.State.PUBLISHED,
    prepackItems: List<ProductCollectionEvent.Item> = listOf(prepackItem(PRODUCT_TOKEN)),
    inactivePrepackItems: List<ProductCollectionEvent.Item> = listOf(),
): ProductCollectionEvent = ProductCollectionEvent(
    token = token,
    version = version,
    state = state,
    description = "Test prepack",
    prepackItems = prepackItems,
    inactivePrepackItems = inactivePrepackItems,
    brandToken = brandToken,
)

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ProductCollectionEventConsumerUnitTest {
    private val fulfillmentProductService = mockk<FulfillmentProductService>()
    private val fulfillmentSyncSettingsService = mockk<FulfillmentSyncSettingsService>()
    private val jobPublisher = mockk<JobPublisher>(relaxed = true)

    private val consumer = ProductCollectionEventConsumer(
        fulfillmentProductService = fulfillmentProductService,
        fulfillmentSyncSettingsService = fulfillmentSyncSettingsService,
        jobPublisher = jobPublisher,
    )

    @BeforeEach
    fun setUp() {
        every {
            fulfillmentProductService.filterFulfilledByFaireBrandsWithActiveIntegration(any())
        } returns setOf(BRAND_TOKEN)
        every {
            fulfillmentSyncSettingsService.filterBrandsWithConfigsEnabled(
                brandTokens = any(),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configTypes = setOf(FulfillmentConfigType.PRODUCT_SYNC, FulfillmentConfigType.PREPACK_SYNC),
            )
        } returns setOf(BRAND_TOKEN)
    }

    @Test
    fun `does nothing when batch is empty`() {
        consumer.consumeBatch(listOf())

        verify(exactly = 0) { jobPublisher.publishInBatch(any<List<FulfillmentSyncProductPrepacksJob>>()) }
    }

    @Test
    fun `publishes sync product prepacks job for eligible FBF brand`() {
        consumer.consumeBatch(listOf(productCollectionEvent()))

        verify(exactly = 1) {
            jobPublisher.publishInBatch(
                listOf(
                    FulfillmentSyncProductPrepacksJob(
                        brandToken = BRAND_TOKEN,
                        productToken = PRODUCT_TOKEN,
                    ),
                ),
            )
        }
    }

    @Test
    fun `skips publishing when brand is not an active FBF brand`() {
        every {
            fulfillmentProductService.filterFulfilledByFaireBrandsWithActiveIntegration(any())
        } returns setOf()

        consumer.consumeBatch(listOf(productCollectionEvent()))

        verify(exactly = 0) {
            fulfillmentSyncSettingsService.filterBrandsWithConfigsEnabled(any(), any(), any())
        }
        verify(exactly = 0) { jobPublisher.publishInBatch(any<List<FulfillmentSyncProductPrepacksJob>>()) }
    }

    @Test
    fun `skips publishing when required sync configs are not enabled for the brand`() {
        every {
            fulfillmentSyncSettingsService.filterBrandsWithConfigsEnabled(
                brandTokens = any(),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configTypes = setOf(FulfillmentConfigType.PRODUCT_SYNC, FulfillmentConfigType.PREPACK_SYNC),
            )
        } returns setOf()

        consumer.consumeBatch(listOf(productCollectionEvent()))

        verify(exactly = 0) { jobPublisher.publishInBatch(any<List<FulfillmentSyncProductPrepacksJob>>()) }
    }

    @Test
    fun `deduplicates events by collection token keeping the highest version`() {
        val olderEvent = productCollectionEvent(
            token = PREPACK_TOKEN,
            version = 1L,
            prepackItems = listOf(prepackItem(PRODUCT_TOKEN)),
        )
        val newerEvent = productCollectionEvent(
            token = PREPACK_TOKEN,
            version = 2L,
            prepackItems = listOf(prepackItem(PRODUCT_TOKEN_2)),
        )

        consumer.consumeBatch(listOf(newerEvent, olderEvent))

        verify(exactly = 1) {
            jobPublisher.publishInBatch(
                listOf(
                    FulfillmentSyncProductPrepacksJob(
                        brandToken = BRAND_TOKEN,
                        productToken = PRODUCT_TOKEN_2,
                    ),
                ),
            )
        }
    }

    @Test
    fun `extracts product tokens from inactive items for deleted or unpublished collections`() {
        val deletedEvent = productCollectionEvent(
            token = PREPACK_TOKEN,
            state = ProductCollection.State.DELETED,
            prepackItems = listOf(),
            inactivePrepackItems = listOf(prepackItem(PRODUCT_TOKEN), prepackItem(PRODUCT_TOKEN_2)),
        )

        consumer.consumeBatch(listOf(deletedEvent))

        verify(exactly = 1) {
            jobPublisher.publishInBatch(
                match<List<FulfillmentSyncProductPrepacksJob>> { jobs ->
                    jobs.toSet() == setOf(
                        FulfillmentSyncProductPrepacksJob(BRAND_TOKEN, PRODUCT_TOKEN),
                        FulfillmentSyncProductPrepacksJob(BRAND_TOKEN, PRODUCT_TOKEN_2),
                    )
                },
            )
        }
    }

    @Test
    fun `deduplicates multiple prepacks referencing the same product into one job`() {
        val firstPrepack = productCollectionEvent(
            token = PREPACK_TOKEN,
            prepackItems = listOf(prepackItem(PRODUCT_TOKEN), prepackItem(PRODUCT_TOKEN)),
        )
        val secondPrepack = productCollectionEvent(
            token = PREPACK_TOKEN_2,
            prepackItems = listOf(prepackItem(PRODUCT_TOKEN)),
        )

        consumer.consumeBatch(listOf(firstPrepack, secondPrepack))

        verify(exactly = 1) {
            jobPublisher.publishInBatch(
                listOf(
                    FulfillmentSyncProductPrepacksJob(
                        brandToken = BRAND_TOKEN,
                        productToken = PRODUCT_TOKEN,
                    ),
                ),
            )
        }
    }

    @Test
    fun `skips publishing when eligible events have no product tokens`() {
        val emptyItemsEvent = productCollectionEvent(
            prepackItems = listOf(),
            inactivePrepackItems = listOf(),
        )

        consumer.consumeBatch(listOf(emptyItemsEvent))

        verify(exactly = 0) { jobPublisher.publishInBatch(any<List<FulfillmentSyncProductPrepacksJob>>()) }
    }

    @Test
    fun `publishes collected jobs once across multiple brands`() {
        every {
            fulfillmentProductService.filterFulfilledByFaireBrandsWithActiveIntegration(any())
        } answers { firstArg<Set<Token<BRAND>>>() }
        every {
            fulfillmentSyncSettingsService.filterBrandsWithConfigsEnabled(any(), any(), any())
        } answers { firstArg<Set<Token<BRAND>>>() }

        consumer.consumeBatch(
            listOf(
                productCollectionEvent(
                    token = PREPACK_TOKEN,
                    brandToken = BRAND_TOKEN,
                    prepackItems = listOf(prepackItem(PRODUCT_TOKEN)),
                ),
                productCollectionEvent(
                    token = PREPACK_TOKEN_2,
                    brandToken = BRAND_TOKEN_2,
                    prepackItems = listOf(prepackItem(PRODUCT_TOKEN_2)),
                ),
            ),
        )

        verify(exactly = 1) {
            jobPublisher.publishInBatch(
                match<List<FulfillmentSyncProductPrepacksJob>> { jobs ->
                    jobs.toSet() == setOf(
                        FulfillmentSyncProductPrepacksJob(BRAND_TOKEN, PRODUCT_TOKEN),
                        FulfillmentSyncProductPrepacksJob(BRAND_TOKEN_2, PRODUCT_TOKEN_2),
                    )
                },
            )
        }
    }
}
