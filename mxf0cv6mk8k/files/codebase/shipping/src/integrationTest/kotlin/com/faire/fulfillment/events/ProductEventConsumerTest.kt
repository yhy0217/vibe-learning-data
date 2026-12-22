package com.faire.fulfillment.events

import com.faire.address.Country
import com.faire.catalogs.products.ProductEvent
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.data.Product
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.FulfillmentTestHelper
import com.faire.shipping.fulfillment.jobs.FulfillmentCreateOrUpdateProductJob
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val PRODUCT_EVENT = ProductEvent(
    token = "p_abc123".toToken(),
    brandToken = "b_a1b2c3".toToken(),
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

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ProductEventConsumerTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var fulfillmentTestHelper: FulfillmentTestHelper

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    fun `only the latest event for each product is turned into a job`() {
        // When - A product event is published
        val anotherProductEvent = PRODUCT_EVENT.copy(version = 2L, name = "Updated product name")
        fulfillmentTestHelper.simulateBrandOnboarding(PRODUCT_EVENT.brandToken)
        actionScopedRequestInformationProvider.enteringActionScope {
            eventBus.simulatePublishBatch(listOf(PRODUCT_EVENT, anotherProductEvent))
        }

        // Then - A single job is created to process the latest product event
        val updateJob = jobPublisher.publishedJobs<FulfillmentCreateOrUpdateProductJob>().single()
        with(updateJob) {
            assertThat(brandToken).isEqualTo(PRODUCT_EVENT.brandToken)
            assertThat(productToken).isEqualTo(PRODUCT_EVENT.token)
            assertThat(productOptionDetails).isEmpty()
        }
    }
}
