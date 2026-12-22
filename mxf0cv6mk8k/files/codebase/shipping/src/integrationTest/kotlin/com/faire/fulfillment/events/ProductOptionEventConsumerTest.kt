package com.faire.fulfillment.events

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.FulfillmentTestHelper
import com.faire.shipping.fulfillment.jobs.FulfillmentCreateOrUpdateProductJob
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val PRODUCT_OPTION_EVENT = ProductOptionEvent(
    token = "po_abc123".toToken(),
    name = "Product Option ABC123",
    productToken = "p_def456".toToken(),
    brandToken = "b_abc123".toToken(),
    lifecycleState = Product.LifecycleState.PUBLISHED,
    state = Product.State.FOR_SALE,
    brandCode = "BRAND-SKU",
    globalTradeItemNumber = null,
    expectedShipDate = null,
    extraDataForCatalogSync = null,
    prices = listOf(),
    version = 2L,
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ProductOptionEventConsumerTest {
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
    fun `event consumer processes product option event by kicking off a job`() {
        // When - A product option event is published
        fulfillmentTestHelper.simulateBrandOnboarding(PRODUCT_OPTION_EVENT.brandToken)
        actionScopedRequestInformationProvider.enteringActionScope {
            eventBus.simulatePublish(PRODUCT_OPTION_EVENT)
        }

        // Then - A job is created to process the product option event
        val updateJob = jobPublisher.publishedJobs<FulfillmentCreateOrUpdateProductJob>().single()
        with(updateJob) {
            assertThat(brandToken).isEqualTo(PRODUCT_OPTION_EVENT.brandToken)
            assertThat(productToken).isEqualTo(PRODUCT_OPTION_EVENT.productToken)
            assertThat(productOptionDetails).hasSize(1)
        }
        with(updateJob.productOptionDetails.single()) {
            assertThat(productOptionToken).isEqualTo(PRODUCT_OPTION_EVENT.token)
            assertThat(optionName).isEqualTo(PRODUCT_OPTION_EVENT.name)
            assertThat(hasTesters).isFalse()
            assertThat(brandCode).isEqualTo(PRODUCT_OPTION_EVENT.brandCode)
            assertThat(gtin).isNull()
            assertThat(tariffCode).isNull()
            assertThat(wholesalePriceCents).isNull()
        }
    }

    @Test
    fun `event consumer extracts USA wholesale price from prices list`() {
        fulfillmentTestHelper.simulateBrandOnboarding(PRODUCT_OPTION_EVENT.brandToken)
        val eventWithPrice = PRODUCT_OPTION_EVENT.copy(
            prices = listOf(
                ProductOption.Price(
                    wholesalePrice = FaireMoney(amountCents = 1500L, currency = "USD"),
                    retailPrice = null,
                    geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                ),
            ),
        )

        actionScopedRequestInformationProvider.enteringActionScope {
            eventBus.simulatePublish(eventWithPrice)
        }

        val details = jobPublisher.publishedJobs<FulfillmentCreateOrUpdateProductJob>().single().productOptionDetails.single()
        assertThat(details.wholesalePriceCents).isEqualTo(1500L)
    }

    @Test
    fun `event consumer sets null wholesale price when no USA price exists`() {
        fulfillmentTestHelper.simulateBrandOnboarding(PRODUCT_OPTION_EVENT.brandToken)
        val eventWithNonUsaPrice = PRODUCT_OPTION_EVENT.copy(
            prices = listOf(
                ProductOption.Price(
                    wholesalePrice = FaireMoney(amountCents = 2000L, currency = "EUR"),
                    retailPrice = null,
                    geoConstraint = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION),
                ),
            ),
        )

        actionScopedRequestInformationProvider.enteringActionScope {
            eventBus.simulatePublish(eventWithNonUsaPrice)
        }

        val details = jobPublisher.publishedJobs<FulfillmentCreateOrUpdateProductJob>().single().productOptionDetails.single()
        assertThat(details.wholesalePriceCents).isNull()
    }

    @Test
    fun `event consumer sets null wholesale price when USA entry has null amount`() {
        fulfillmentTestHelper.simulateBrandOnboarding(PRODUCT_OPTION_EVENT.brandToken)
        val eventWithNullUsaPrice = PRODUCT_OPTION_EVENT.copy(
            prices = listOf(
                ProductOption.Price(
                    wholesalePrice = FaireMoney(amountCents = null, currency = "USD"),
                    retailPrice = null,
                    geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                ),
            ),
        )

        actionScopedRequestInformationProvider.enteringActionScope {
            eventBus.simulatePublish(eventWithNullUsaPrice)
        }

        val details = jobPublisher.publishedJobs<FulfillmentCreateOrUpdateProductJob>().single().productOptionDetails.single()
        assertThat(details.wholesalePriceCents).isNull()
    }

    @Test
    fun `event consumer processes multiple option events for the same product with a single job`() {
        // When - Multiple product option events for the same product are published
        fulfillmentTestHelper.simulateBrandOnboarding(PRODUCT_OPTION_EVENT.brandToken)
        val anotherProductOptionEvent = PRODUCT_OPTION_EVENT.copy(
            token = "po_xyz789".toToken(),
            name = "Product Option XYZ789",
        )
        actionScopedRequestInformationProvider.enteringActionScope {
            eventBus.simulatePublishBatch(listOf(PRODUCT_OPTION_EVENT, anotherProductOptionEvent))
        }

        // Then - A single job is created to process both product option events
        val updateJobs = jobPublisher.publishedJobs<FulfillmentCreateOrUpdateProductJob>()
        assertThat(updateJobs).hasSize(1)
        val eventDetails = updateJobs.single().productOptionDetails
        assertThat(eventDetails).hasSize(2)
    }

    @Test
    fun `event consumer processes multiple option events for different products with different jobs`() {
        // When - Multiple product option events for different products are published
        fulfillmentTestHelper.simulateBrandOnboarding(PRODUCT_OPTION_EVENT.brandToken)
        val anotherProductOptionEvent = PRODUCT_OPTION_EVENT.copy(
            productToken = "p_zzz987".toToken(),
            token = "po_xyz789".toToken(),
            name = "Product Option XYZ789",
        )
        actionScopedRequestInformationProvider.enteringActionScope {
            eventBus.simulatePublishBatch(listOf(PRODUCT_OPTION_EVENT, anotherProductOptionEvent))
        }

        // Then - A single job is created to process both product option events
        val updateJobs = jobPublisher.publishedJobs<FulfillmentCreateOrUpdateProductJob>()
        assertThat(updateJobs).hasSize(2)
        assertThat(updateJobs.map { it.productOptionDetails }).allMatch { it.size == 1 }
    }

    @Test
    fun `event consumer keeps latest event per option token for a product`() {
        fulfillmentTestHelper.simulateBrandOnboarding(PRODUCT_OPTION_EVENT.brandToken)

        val staleDefaultEvent = PRODUCT_OPTION_EVENT.copy(
            token = "po_aaca4at3zr".toToken(),
            name = "default",
            version = 10L,
        )
        val updatedDutchEvent = PRODUCT_OPTION_EVENT.copy(
            token = "po_aaca4at3zr".toToken(),
            name = "Dutch",
            version = 11L,
        )
        val finnishNewOptionEvent = PRODUCT_OPTION_EVENT.copy(
            token = "po_finnish".toToken(),
            name = "Finnish",
            version = 1L,
        )

        actionScopedRequestInformationProvider.enteringActionScope {
            eventBus.simulatePublishBatch(listOf(staleDefaultEvent, updatedDutchEvent, finnishNewOptionEvent))
        }

        val updateJobs = jobPublisher.publishedJobs<FulfillmentCreateOrUpdateProductJob>()
        assertThat(updateJobs).hasSize(1)

        val optionDetails = updateJobs.single().productOptionDetails
        assertThat(optionDetails).hasSize(2)
        assertThat(optionDetails).anyMatch {
            it.productOptionToken.id == "po_aaca4at3zr" && it.optionName == "Dutch"
        }
        assertThat(optionDetails).anyMatch {
            it.productOptionToken.id == "po_finnish" && it.optionName == "Finnish"
        }
        assertThat(optionDetails).noneMatch {
            it.productOptionToken.id == "po_aaca4at3zr" && it.optionName == "default"
        }
    }
}
