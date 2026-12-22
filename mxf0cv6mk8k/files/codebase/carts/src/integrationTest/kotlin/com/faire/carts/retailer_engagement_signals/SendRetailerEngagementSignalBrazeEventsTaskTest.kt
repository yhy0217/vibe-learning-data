package com.faire.carts.retailer_engagement_signals

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailer_engagement_signals.RetailerEngagementActionType.BRAND_SEARCH
import com.faire.carts.retailer_engagement_signals.RetailerEngagementActionType.BRAND_VIEW
import com.faire.carts.retailer_engagement_signals.RetailerEngagementActionType.PRODUCT_VIEW
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.comms_planner.braze.eventsender.SendBrazeEventRequest
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import com.faire.jobqueue.TestJobPublisher
import com.faire.vendor.braze.BrazeEventName
import com.faire.vendor.braze.BrazeEventProperties
import com.faire.vendor.braze.client_data.BrandCartEngagementItem
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.Duration
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private val SEVEN_AND_A_HALF_HOURS = Duration.standardMinutes(450)

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_MARKETING)
internal class SendRetailerEngagementSignalBrazeEventsTaskTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var task: SendRetailerEngagementSignalBrazeEventsTask

    @Inject
    private lateinit var provider: RetailerEngagementSignalsDynamoProvider

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var gson: Gson

    @Test
    fun `sends a product view reminder for a recently viewed product still in the retailer's cart`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(name = "Acme Goods")
        val product = testSetupHelper.publishProduct(brandToken = brand.token, name = "Ceramic Mug")
        addToCart(retailer, product)
        recordSignal(
            retailer = retailer,
            actionType = PRODUCT_VIEW,
            entityToken = product.token.id,
            brandToken = brand.token,
            interactionCount = 2L,
            isRepeatInteraction = true,
        )

        val events = sendAndListEvents(BrazeEventName.PRODUCT_VIEW_ENGAGEMENT_CART_REMINDER)

        assertThat(events.map { it.userToken }).containsExactly(retailer.userToken)
        with(events.single().properties().productViewEngagementData!!) {
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(productName).isEqualTo("Ceramic Mug")
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(brandName).isEqualTo("Acme Goods")
            assertThat(interactionCount).isEqualTo(2L)
            assertThat(isRepeatInteraction).isTrue()
        }
    }

    @Test
    fun `skips a product view reminder when the product has no name`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(name = "Acme Goods")
        val product = testSetupHelper.publishProduct(brandToken = brand.token, name = "")
        addToCart(retailer, product)
        recordSignal(retailer, PRODUCT_VIEW, product.token.id, brand.token)

        assertThat(sendAndListEvents(BrazeEventName.PRODUCT_VIEW_ENGAGEMENT_CART_REMINDER)).isEmpty()
    }

    @Test
    fun `skips a product view reminder when the brand cannot be loaded`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(name = "Acme Goods")
        val product = testSetupHelper.publishProduct(brandToken = brand.token, name = "Ceramic Mug")
        addToCart(retailer, product)
        recordSignal(retailer, PRODUCT_VIEW, product.token.id, brandToken = Token.generate<BRAND>())

        assertThat(sendAndListEvents(BrazeEventName.PRODUCT_VIEW_ENGAGEMENT_CART_REMINDER)).isEmpty()
    }

    @Test
    fun `sends a brand view reminder for a recently viewed brand still in the retailer's cart`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(name = "Acme Goods")
        val mug = testSetupHelper.publishProduct(brandToken = brand.token, name = "Ceramic Mug")
        val bowl = testSetupHelper.publishProduct(brandToken = brand.token, name = "Serving Bowl")
        addToCart(retailer, mug, bowl)
        recordSignal(retailer, BRAND_VIEW, brand.token.id, brand.token)

        val events = sendAndListEvents(BrazeEventName.BRAND_VIEW_ENGAGEMENT_CART_REMINDER)

        assertThat(events.map { it.userToken }).containsExactly(retailer.userToken)
        with(events.single().properties().brandViewEngagementData!!) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(brandName).isEqualTo("Acme Goods")
            assertThat(brandCartItems).containsExactly(
                BrandCartEngagementItem(productToken = bowl.token.id, productName = "Serving Bowl"),
                BrandCartEngagementItem(productToken = mug.token.id, productName = "Ceramic Mug"),
            )
            assertThat(interactionCount).isEqualTo(1L)
            assertThat(isRepeatInteraction).isFalse()
        }
    }

    @Test
    fun `brand view reminder leaves out cart products that have no name`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(name = "Acme Goods")
        val mug = testSetupHelper.publishProduct(brandToken = brand.token, name = "Ceramic Mug")
        val unnamed = testSetupHelper.publishProduct(brandToken = brand.token, name = "")
        addToCart(retailer, mug, unnamed)
        recordSignal(retailer, BRAND_VIEW, brand.token.id, brand.token)

        val events = sendAndListEvents(BrazeEventName.BRAND_VIEW_ENGAGEMENT_CART_REMINDER)

        assertThat(events.single().properties().brandViewEngagementData!!.brandCartItems).containsExactly(
            BrandCartEngagementItem(productToken = mug.token.id, productName = "Ceramic Mug"),
        )
    }

    @Test
    fun `brand view reminder sends only the six most recently added cart products`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(name = "Acme Goods")
        val products = (1..7).map { testSetupHelper.publishProduct(brandToken = brand.token, name = "Product $it") }
        addToCart(retailer, *products.toTypedArray())
        recordSignal(retailer, BRAND_VIEW, brand.token.id, brand.token)

        val events = sendAndListEvents(BrazeEventName.BRAND_VIEW_ENGAGEMENT_CART_REMINDER)

        assertThat(events.single().properties().brandViewEngagementData!!.brandCartItems)
            .containsExactlyElementsOf(
                products.reversed().take(6).map { product ->
                    BrandCartEngagementItem(productToken = product.token.id, productName = product.name)
                },
            )
    }

    @Test
    fun `skips a brand view reminder when the brand has no name`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(name = "")
        val mug = testSetupHelper.publishProduct(brandToken = brand.token, name = "Ceramic Mug")
        addToCart(retailer, mug)
        recordSignal(retailer, BRAND_VIEW, brand.token.id, brand.token)

        assertThat(sendAndListEvents(BrazeEventName.BRAND_VIEW_ENGAGEMENT_CART_REMINDER)).isEmpty()
    }

    @Test
    fun `skips a brand view reminder when none of the brand's cart products have names`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(name = "Acme Goods")
        val unnamed = testSetupHelper.publishProduct(brandToken = brand.token, name = "")
        addToCart(retailer, unnamed)
        recordSignal(retailer, BRAND_VIEW, brand.token.id, brand.token)

        assertThat(sendAndListEvents(BrazeEventName.BRAND_VIEW_ENGAGEMENT_CART_REMINDER)).isEmpty()
    }

    @Test
    fun `sends a brand search reminder for a recently searched brand still in the retailer's cart`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(name = "Acme Goods")
        val mug = testSetupHelper.publishProduct(brandToken = brand.token, name = "Ceramic Mug")
        val bowl = testSetupHelper.publishProduct(brandToken = brand.token, name = "Serving Bowl")
        addToCart(retailer, mug, bowl)
        recordSignal(retailer, BRAND_SEARCH, brand.token.id, brand.token)

        val events = sendAndListEvents(BrazeEventName.BRAND_SEARCH_ENGAGEMENT_CART_REMINDER)

        assertThat(events.map { it.userToken }).containsExactly(retailer.userToken)
        with(events.single().properties().brandSearchEngagementData!!) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(brandName).isEqualTo("Acme Goods")
            assertThat(brandCartItems).containsExactly(
                BrandCartEngagementItem(productToken = bowl.token.id, productName = "Serving Bowl"),
                BrandCartEngagementItem(productToken = mug.token.id, productName = "Ceramic Mug"),
            )
            assertThat(interactionCount).isEqualTo(1L)
            assertThat(isRepeatInteraction).isFalse()
        }
    }

    private fun addToCart(retailer: RetailerUserTester, vararg products: ProductEvent) {
        for (product in products) {
            retailer.addToCart(
                product = product,
                productOption = testSetupHelper.createProductOption(productToken = product.token),
            )
            clock.advance(1, TimeUnit.MINUTES)
        }
    }

    private fun recordSignal(
        retailer: RetailerUserTester,
        actionType: RetailerEngagementActionType,
        entityToken: String,
        brandToken: Token<BRAND>,
        interactionCount: Long = 1L,
        isRepeatInteraction: Boolean = false,
    ) {
        dataProviderTester.insertIntoDynamo(
            provider,
            mapOf(
                RetailerEngagementSignalKey(retailer.retailerToken, actionType, entityToken) to
                    RetailerEngagementSignalValue(
                        isRepeatInteraction = isRepeatInteraction,
                        interactionCount = interactionCount,
                        lastOccurredAt = clock.currentDateTime().minus(SEVEN_AND_A_HALF_HOURS),
                        brandToken = brandToken,
                        cartToken = retailer.cartToken,
                    ),
            ),
        )
    }

    private fun sendAndListEvents(eventName: BrazeEventName): List<SendBrazeEventRequest> {
        jobPublisher.runJobs(true)
        task.doWork()
        return eventBus.listPublishedEvents<SendBrazeEventRequest>().filter { it.eventName == eventName }
    }

    private fun SendBrazeEventRequest.properties(): BrazeEventProperties =
        gson.fromJson(propertiesJson, BrazeEventProperties::class.java)
}
