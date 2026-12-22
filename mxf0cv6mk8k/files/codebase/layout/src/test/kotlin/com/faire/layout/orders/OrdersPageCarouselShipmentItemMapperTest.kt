package com.faire.layout.orders

import com.faire.common.UrlFactoryTestFixture
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.localization.MergedResourceBundleCacheResetter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.useragent.UserAgent
import com.faire.core.time.TestClock
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.proto.data.Action
import com.faire.proto.data.BrandOrderStateInfoV3
import com.faire.proto.data.BrandOrderStateInfoV3.BrandOrderClientState
import com.faire.proto.data.DeliveryWindow
import com.faire.proto.data.Image
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.OpenModalAction
import com.faire.proto.data.OpenModalAction.OpenFulfillmentOrderTrackingDetailModal
import com.faire.proto.data.OpenModalAction.OpenOrderTrackingDetailModal
import com.faire.proto.data.OrdersPageBannerCarouselComponent.BrandIdentity
import com.faire.proto.data.RecentBrandOrderShipmentUpdatesResponse.BrandOrderShipmentUpdate
import com.faire.proto.data.RecentShipmentUpdatesResponse.BrandOrderUpdate
import com.faire.proto.data.RecentShipmentUpdatesResponse.FulfillmentOrderUpdate
import com.faire.proto.data.RecentShipmentUpdatesResponse.RecentShipmentUpdate
import com.faire.proto.data.ServerColor
import com.faire.proto.slate.foundations.Color
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.TimeZone

private const val BRAND_ORDER_TOKEN = "bo_carousel"
private const val ORDER_TOKEN = "o_carousel"
private const val FULFILLMENT_ORDER_TOKEN = "fo_carousel"
private const val BRAND_TOKEN = "b_carousel"
private const val BRAND_NAME = "Carousel Brand"
private const val BRAND_AVATAR_URL = "https://cdn.example.com/avatar.jpg"
private const val PRODUCT_IMAGE_URL = "https://cdn.example.com/product.jpg"
private val DELAYED_TITLE_COLOR = ServerColor(slateColor = Color.MESSAGE_TEXT_CRITICAL)

private const val IPHONE_SAFARI_USER_AGENT =
    "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 " +
        "(KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"
private const val ANDROID_CHROME_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
private const val DESKTOP_CHROME_USER_AGENT =
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

@TagProductArea(ProductArea.RETAILER_ORDER_MANAGEMENT)
internal class OrdersPageCarouselShipmentItemMapperTest {
    @get:Rule
    val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val stringTranslator = FakeEnglishStringTranslator()
    private val dateFormatter = mockk<DateFormatter>()
    private val clock = TestClock()
    private val requestInformation = mockk<RequestInformation>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>> {
        every { getIfInScope() } returns requestInformation
    }

    private val mapper = OrdersPageCarouselShipmentItemMapper(
        stringTranslator = stringTranslator,
        dateFormatter = dateFormatter,
        clock = clock,
        requestInformationProvider = requestInformationProvider,
        urlFactoryBuilderProvider = UrlFactoryTestFixture.createUrlFactoryBuilderProvider(
            baseUrl = "https://www.faire.com/".toHttpUrl(),
            settings = mockk(relaxed = true),
        ),
    )

    @Before
    fun setUp() {
        MergedResourceBundleCacheResetter().reset()
        clock.setNow(DateTime(2024, 1, 15, 12, 0, DateTimeZone.UTC))
        every { requestInformation.timeZone } returns TimeZone.getTimeZone("UTC")
        every { requestInformation.isMobileApp } returns false
        every { requestInformation.userAgent } returns UserAgent.from(DESKTOP_CHROME_USER_AGENT)
        every { dateFormatter.format(any<DateTime>(), FaireDateFormat.SHORT_DATE) } answers {
            firstArg<DateTime>().toString("MMM d")
        }
    }

    @Test
    fun `empty updates returns empty list`() {
        assertThat(mapper.map(listOf())).isEmpty()
    }

    @Test
    fun `v2 brand order updates map like v1 updates`() {
        val updates = listOf(
            deliveredUpdate(brandOrderToken = "bo_review", changedAt = clock.currentDateTime().minusDays(1).millis),
            shippedUpdate(
                brandOrderToken = "bo_shipped",
                deliveryStart = clock.currentDateTime().plusDays(2).millis,
            ),
        )
        val v2Updates = updates.map { update -> RecentShipmentUpdate(brandOrder = brandOrderUpdate(update)) }

        assertThat(mapper.mapV2(v2Updates)).isEqualTo(mapper.map(updates))
    }

    @Test
    fun `fulfillment order tracking card shows the lead brand and opens the fulfillment order modal`() {
        val tracking = mapper.mapV2(
            listOf(fulfillmentOrderUpdate(state = BrandOrderClientState.SHIPMENT_SCHEDULED)),
        ).single().item.orderTracking!!

        assertThat(tracking.brand).isEqualTo(
            BrandIdentity(
                avatar = Image(url = BRAND_AVATAR_URL),
                name = BRAND_NAME,
                brandToken = BRAND_TOKEN,
                additionalBrandsLabel = "+ 2 others",
            ),
        )
        assertThat(tracking.brandOrderToken).isNull()
        assertThat(tracking.productPile!!.images.map { it.url })
            .containsExactly("$PRODUCT_IMAGE_URL/1", "$PRODUCT_IMAGE_URL/2")
        assertThat(tracking.productPile!!.overflowCount).isEqualTo(4)
        assertThat(tracking.onClick).containsExactly(
            Action(
                openModal = OpenModalAction(
                    openFulfillmentOrderTrackingDetailModal = OpenFulfillmentOrderTrackingDetailModal(
                        fulfillmentOrderToken = FULFILLMENT_ORDER_TOKEN,
                        orderToken = ORDER_TOKEN,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `mobile routes fulfillment order and multi-brand Faire Source cards to Faire Source pages`() {
        every { requestInformation.isMobileApp } returns true
        val reviewsLink = "/orders/$ORDER_TOKEN/source/$FULFILLMENT_ORDER_TOKEN/reviews?brandOrderTokens=bo_1,bo_2"
        val faireSourceOrderDetailsLink = "/orders/$ORDER_TOKEN/source"

        val items = mapper.mapV2(
            listOf(
                fulfillmentOrderUpdate(state = BrandOrderClientState.SHIPMENT_SCHEDULED),
                fulfillmentOrderUpdate(state = BrandOrderClientState.DELIVERED),
                RecentShipmentUpdate(
                    brandOrder = brandOrderUpdate(scheduledUpdate(brandOrderToken = "bo_multi_brand"))
                        .copy(isInMultiBrandFaireSourceOrder = true),
                ),
                RecentShipmentUpdate(
                    brandOrder = brandOrderUpdate(
                        deliveredUpdate(brandOrderToken = "bo_multi_brand_delivered", changedAt = null),
                    ).copy(isInMultiBrandFaireSourceOrder = true),
                ),
                RecentShipmentUpdate(brandOrder = brandOrderUpdate(scheduledUpdate(brandOrderToken = "bo_single"))),
            ),
        )

        assertThat(items.map { it.item.orderTracking?.onClick ?: it.item.orderReview!!.onClick }).containsExactly(
            listOf(Action(navigate = NavigateAction(link = faireSourceOrderDetailsLink))),
            listOf(Action(navigate = NavigateAction(link = faireSourceOrderDetailsLink))),
            listOf(Action(navigate = NavigateAction(link = faireSourceOrderDetailsLink))),
            listOf(Action(navigate = NavigateAction(link = faireSourceOrderDetailsLink))),
            listOf(
                Action(navigate = NavigateAction(link = "/orders/$ORDER_TOKEN/$BRAND_TOKEN?brandOrderToken=bo_single")),
            ),
        )
        assertThat(items[1].item.orderReview!!.reviewPrompt!!.onClick).containsExactly(
            Action(navigate = NavigateAction(link = reviewsLink)),
        )
    }

    @Test
    fun `cards carry the fulfillment order token and multi-brand flag for analytics`() {
        val items = mapper.mapV2(
            listOf(
                fulfillmentOrderUpdate(state = BrandOrderClientState.SHIPMENT_SCHEDULED),
                RecentShipmentUpdate(
                    brandOrder = brandOrderUpdate(scheduledUpdate(brandOrderToken = "bo_multi_brand"))
                        .copy(isInMultiBrandFaireSourceOrder = true),
                ),
                RecentShipmentUpdate(brandOrder = brandOrderUpdate(scheduledUpdate(brandOrderToken = "bo_single"))),
                fulfillmentOrderUpdate(state = BrandOrderClientState.DELIVERED),
                RecentShipmentUpdate(
                    brandOrder = brandOrderUpdate(
                        deliveredUpdate(brandOrderToken = "bo_multi_brand_delivered", changedAt = null),
                    ).copy(isInMultiBrandFaireSourceOrder = true),
                ),
                RecentShipmentUpdate(
                    brandOrder = brandOrderUpdate(
                        deliveredUpdate(brandOrderToken = "bo_single_delivered", changedAt = null),
                    ),
                ),
            ),
        )

        assertThat(
            items.map { mappedItem ->
                Triple(
                    mappedItem.item.orderReview != null,
                    mappedItem.fulfillmentOrderToken,
                    mappedItem.isInMultiBrandFaireSourceOrder,
                )
            },
        ).containsExactly(
            Triple(false, FULFILLMENT_ORDER_TOKEN, true),
            Triple(false, null, true),
            Triple(false, null, false),
            Triple(true, FULFILLMENT_ORDER_TOKEN, true),
            Triple(true, null, true),
            Triple(true, null, false),
        )
    }

    @Test
    fun `additional brands label is pluralized and omitted without other brands`() {
        val labels = listOf(null, 0, 1, 2).map { additionalBrandCount ->
            mapper.mapV2(
                listOf(
                    fulfillmentOrderUpdate(
                        state = BrandOrderClientState.SHIPMENT_SCHEDULED,
                        additionalBrandCount = additionalBrandCount,
                    ),
                ),
            ).single().item.orderTracking!!.brand!!.additionalBrandsLabel
        }

        assertThat(labels).containsExactly(null, null, "+ 1 other", "+ 2 others")
    }

    @Test
    fun `delivered fulfillment order review stars open the Faire Source reviews page`() {
        val review = mapper.mapV2(
            listOf(fulfillmentOrderUpdate(state = BrandOrderClientState.DELIVERED)),
        ).single().item.orderReview!!
        val reviewsLink = "/orders/$ORDER_TOKEN/source/$FULFILLMENT_ORDER_TOKEN/reviews?brandOrderTokens=bo_1,bo_2"

        assertThat(review.brandOrderToken).isNull()
        assertThat(review.brand!!.additionalBrandsLabel).isEqualTo("+ 2 others")
        assertThat(review.reviewPrompt!!.onClick).containsExactly(Action(navigate = NavigateAction(link = reviewsLink)))
        assertThat(review.reviewLinks.map { it.rating }).containsExactly(1, 2, 3, 4, 5)
        assertThat(review.reviewLinks.map { it.onClick }).allSatisfy { onClick ->
            assertThat(onClick).containsExactly(Action(navigate = NavigateAction(link = reviewsLink)))
        }
    }

    @Test
    fun `delivered fulfillment order without reviewable brand orders links to the reviews page without tokens`() {
        val review = mapper.mapV2(
            listOf(
                fulfillmentOrderUpdate(
                    state = BrandOrderClientState.DELIVERED,
                    reviewableBrandOrderTokens = listOf(),
                ),
            ),
        ).single().item.orderReview!!

        assertThat(review.reviewPrompt!!.onClick).containsExactly(
            Action(navigate = NavigateAction(link = "/orders/$ORDER_TOKEN/source/$FULFILLMENT_ORDER_TOKEN/reviews")),
        )
    }

    @Test
    fun `skips fulfillment order updates without a fulfillment order token`() {
        assertThat(
            mapper.mapV2(
                listOf(
                    fulfillmentOrderUpdate(state = BrandOrderClientState.SHIPPED, fulfillmentOrderToken = null),
                    fulfillmentOrderUpdate(state = BrandOrderClientState.DELIVERED, fulfillmentOrderToken = null),
                ),
            ),
        ).isEmpty()
    }

    @Test
    fun `preserves input order across tracking and review items`() {
        val items = mapper.map(
            listOf(
                deliveredUpdate(brandOrderToken = "bo_review", changedAt = clock.currentDateTime().minusDays(1).millis),
                shippedUpdate(
                    brandOrderToken = "bo_shipped",
                    deliveryStart = clock.currentDateTime().plusDays(2).millis,
                ),
                scheduledUpdate(brandOrderToken = "bo_scheduled"),
            ),
        )

        assertThat(items.map { it.item.orderReview?.brandOrderToken ?: it.item.orderTracking?.brandOrderToken })
            .containsExactly("bo_review", "bo_shipped", "bo_scheduled")
        assertThat(items[0].item.orderReview).isNotNull()
        assertThat(items[1].item.orderTracking).isNotNull()
        assertThat(items[2].item.orderTracking).isNotNull()
    }

    @Test
    fun `brand shipping delayed with past delivery end produces shipment delayed tile`() {
        val pastEnd = clock.currentDateTime().minusDays(3)
        val items = mapper.map(
            listOf(
                BrandOrderShipmentUpdate(
                    orderToken = ORDER_TOKEN,
                    brandOrderToken = BRAND_ORDER_TOKEN,
                    brandToken = BRAND_TOKEN,
                    brandName = BRAND_NAME,
                    brandImage = Image(url = BRAND_AVATAR_URL),
                    productOptionImages = listOf(Image(url = PRODUCT_IMAGE_URL)),
                    totalProducts = 1,
                    brandOrderStateInfo = BrandOrderStateInfoV3(
                        state = BrandOrderClientState.BRAND_SHIPPING_DELAYED,
                    ),
                    expectedDeliveryWindow = DeliveryWindow(
                        startDate = pastEnd.millis,
                        windowDays = 0,
                    ),
                ),
            ),
        )

        with(items.single().item.orderTracking!!) {
            assertThat(title).isEqualTo(
                stringTranslator.get("orders_page_banner_carousel.title.shipment_delayed"),
            )
            assertThat(titleColor).isEqualTo(DELAYED_TITLE_COLOR)
        }
        assertThat(items.single().item.orderReview).isNull()
    }

    @Test
    fun `brand shipping delayed without past delivery end falls back to arriving by end date`() {
        val futureStart = clock.currentDateTime().plusDays(5)
        val items = mapper.map(
            listOf(
                BrandOrderShipmentUpdate(
                    orderToken = ORDER_TOKEN,
                    brandOrderToken = BRAND_ORDER_TOKEN,
                    brandToken = BRAND_TOKEN,
                    brandName = BRAND_NAME,
                    brandOrderStateInfo = BrandOrderStateInfoV3(
                        state = BrandOrderClientState.BRAND_SHIPPING_DELAYED,
                    ),
                    expectedDeliveryWindow = DeliveryWindow(
                        startDate = futureStart.millis,
                        windowDays = 2,
                    ),
                ),
            ),
        )

        assertThat(items.single().item.orderTracking!!.title).isEqualTo(
            stringTranslator.get(
                "orders_page_banner_carousel.title.arriving_by_date",
                mapOf("date" to "Jan 22"),
            ),
        )
        assertThat(items.single().item.orderTracking!!.titleColor).isNull()
    }

    @Test
    fun `shipment scheduled produces shipment scheduled title`() {
        val items = mapper.map(listOf(scheduledUpdate(brandOrderToken = BRAND_ORDER_TOKEN)))

        assertThat(items.single().item.orderTracking!!.title).isEqualTo(
            stringTranslator.get("orders_page_banner_carousel.title.shipment_scheduled"),
        )
        assertThat(items.single().item.orderTracking!!.titleColor).isNull()
    }

    @Test
    fun `arriving today tomorrow on date and in transit titles`() {
        assertThat(
            mapper.map(
                listOf(shippedUpdate(deliveryStart = clock.currentTimeMillis())),
            ).single().item.orderTracking!!.title,
        ).isEqualTo(stringTranslator.get("orders_page_banner_carousel.title.arriving_today"))

        assertThat(
            mapper.map(
                listOf(shippedUpdate(deliveryStart = clock.currentDateTime().plusDays(1).millis)),
            ).single().item.orderTracking!!.title,
        ).isEqualTo(stringTranslator.get("orders_page_banner_carousel.title.arriving_tomorrow"))

        assertThat(
            mapper.map(
                listOf(shippedUpdate(deliveryStart = clock.currentDateTime().plusDays(3).millis)),
            ).single().item.orderTracking!!.title,
        ).isEqualTo(
            stringTranslator.get(
                "orders_page_banner_carousel.title.arriving_on_date",
                mapOf("date" to "Jan 18"),
            ),
        )

        assertThat(
            mapper.map(
                listOf(
                    BrandOrderShipmentUpdate(
                        orderToken = ORDER_TOKEN,
                        brandOrderToken = BRAND_ORDER_TOKEN,
                        brandToken = BRAND_TOKEN,
                        brandOrderStateInfo = BrandOrderStateInfoV3(state = BrandOrderClientState.SHIPPED),
                    ),
                ),
            ).single().item.orderTracking!!.title,
        ).isEqualTo(stringTranslator.get("orders_page_banner_carousel.title.in_transit"))
    }

    @Test
    fun `overdue arriving window falls back to in transit`() {
        val items = mapper.map(
            listOf(shippedUpdate(deliveryStart = clock.currentDateTime().minusDays(2).millis)),
        )

        assertThat(items.single().item.orderTracking!!.title).isEqualTo(
            stringTranslator.get("orders_page_banner_carousel.title.in_transit"),
        )
        assertThat(items.single().item.orderTracking!!.titleColor).isNull()
    }

    @Test
    fun `multi day delivery window uses arriving by end date title`() {
        val futureRangeStart = clock.currentDateTime().plusDays(5)
        assertThat(
            mapper.map(
                listOf(
                    shippedUpdate(
                        deliveryStart = futureRangeStart.millis,
                        windowDays = 3,
                    ),
                ),
            ).single().item.orderTracking!!.title,
        ).isEqualTo(
            stringTranslator.get(
                "orders_page_banner_carousel.title.arriving_by_date",
                mapOf("date" to "Jan 23"),
            ),
        )

        val rangeContainingToday = clock.currentDateTime().minusDays(1)
        assertThat(
            mapper.map(
                listOf(
                    shippedUpdate(
                        deliveryStart = rangeContainingToday.millis,
                        windowDays = 3,
                    ),
                ),
            ).single().item.orderTracking!!.title,
        ).isEqualTo(
            stringTranslator.get(
                "orders_page_banner_carousel.title.arriving_by_date",
                mapOf("date" to "Jan 17"),
            ),
        )

        val rangeEndingToday = clock.currentDateTime().minusDays(3)
        assertThat(
            mapper.map(
                listOf(
                    shippedUpdate(
                        deliveryStart = rangeEndingToday.millis,
                        windowDays = 3,
                    ),
                ),
            ).single().item.orderTracking!!.title,
        ).isEqualTo(
            stringTranslator.get(
                "orders_page_banner_carousel.title.arriving_by_date",
                mapOf("date" to "Jan 15"),
            ),
        )

        val expiredRangeStart = clock.currentDateTime().minusDays(5)
        assertThat(
            mapper.map(
                listOf(
                    shippedUpdate(
                        deliveryStart = expiredRangeStart.millis,
                        windowDays = 2,
                    ),
                ),
            ).single().item.orderTracking!!.title,
        ).isEqualTo(stringTranslator.get("orders_page_banner_carousel.title.in_transit"))
    }

    @Test
    fun `point and single day windows keep arriving today or tomorrow`() {
        assertThat(
            mapper.map(
                listOf(shippedUpdate(deliveryStart = clock.currentTimeMillis(), windowDays = 0)),
            ).single().item.orderTracking!!.title,
        ).isEqualTo(stringTranslator.get("orders_page_banner_carousel.title.arriving_today"))

        assertThat(
            mapper.map(
                listOf(
                    shippedUpdate(
                        deliveryStart = clock.currentDateTime().plusDays(1).millis,
                        windowDays = 0,
                    ),
                ),
            ).single().item.orderTracking!!.title,
        ).isEqualTo(stringTranslator.get("orders_page_banner_carousel.title.arriving_tomorrow"))

        assertThat(
            mapper.map(
                listOf(shippedUpdate(deliveryStart = clock.currentTimeMillis(), windowDays = 1)),
            ).single().item.orderTracking!!.title,
        ).isEqualTo(stringTranslator.get("orders_page_banner_carousel.title.arriving_today"))

        assertThat(
            mapper.map(
                listOf(
                    shippedUpdate(
                        deliveryStart = clock.currentDateTime().plusDays(1).millis,
                        windowDays = 1,
                    ),
                ),
            ).single().item.orderTracking!!.title,
        ).isEqualTo(stringTranslator.get("orders_page_banner_carousel.title.arriving_tomorrow"))
    }

    @Test
    fun `product pile images and overflow count`() {
        val items = mapper.map(
            listOf(
                BrandOrderShipmentUpdate(
                    orderToken = ORDER_TOKEN,
                    brandOrderToken = BRAND_ORDER_TOKEN,
                    brandToken = BRAND_TOKEN,
                    brandName = BRAND_NAME,
                    brandImage = Image(url = BRAND_AVATAR_URL),
                    productOptionImages = listOf(
                        Image(url = "$PRODUCT_IMAGE_URL/1"),
                        Image(url = "$PRODUCT_IMAGE_URL/2"),
                        Image(url = "$PRODUCT_IMAGE_URL/3"),
                        Image(url = ""),
                    ),
                    totalProducts = 11,
                    brandOrderStateInfo = BrandOrderStateInfoV3(state = BrandOrderClientState.SHIPPED),
                    expectedDeliveryWindow = DeliveryWindow(
                        startDate = clock.currentDateTime().plusDays(2).millis,
                        windowDays = 0,
                    ),
                ),
            ),
        )

        with(items.single().item.orderTracking!!) {
            assertThat(brand!!.name).isEqualTo(BRAND_NAME)
            assertThat(brand!!.avatar!!.url).isEqualTo(BRAND_AVATAR_URL)
            assertThat(brand!!.brandToken).isEqualTo(BRAND_TOKEN)
            assertThat(productPile!!.images.map { it.url }).containsExactly(
                "$PRODUCT_IMAGE_URL/1",
                "$PRODUCT_IMAGE_URL/2",
            )
            assertThat(productPile!!.overflowCount).isEqualTo(9)
            assertThat(brandOrderToken).isEqualTo(BRAND_ORDER_TOKEN)
        }
    }

    @Test
    fun `product pile deduplicates images by url and keeps total-product overflow`() {
        val items = mapper.map(
            listOf(
                BrandOrderShipmentUpdate(
                    orderToken = ORDER_TOKEN,
                    brandOrderToken = BRAND_ORDER_TOKEN,
                    brandToken = BRAND_TOKEN,
                    brandName = BRAND_NAME,
                    brandImage = Image(url = BRAND_AVATAR_URL),
                    productOptionImages = listOf(
                        Image(url = PRODUCT_IMAGE_URL, type = Image.Type.HERO),
                        Image(url = PRODUCT_IMAGE_URL, type = Image.Type.PRODUCT),
                        Image(url = "$PRODUCT_IMAGE_URL/other"),
                        Image(url = ""),
                    ),
                    totalProducts = 7,
                    brandOrderStateInfo = BrandOrderStateInfoV3(state = BrandOrderClientState.SHIPPED),
                    expectedDeliveryWindow = DeliveryWindow(
                        startDate = clock.currentDateTime().plusDays(2).millis,
                        windowDays = 0,
                    ),
                ),
            ),
        )

        with(items.single().item.orderTracking!!.productPile!!) {
            assertThat(images.map { it.url }).containsExactly(
                PRODUCT_IMAGE_URL,
                "$PRODUCT_IMAGE_URL/other",
            )
            assertThat(images.single { it.url == PRODUCT_IMAGE_URL }.type).isEqualTo(Image.Type.HERO)
            assertThat(overflowCount).isEqualTo(5)
        }
    }

    @Test
    fun `omits brand processing delayed updates and preserves remaining order`() {
        val items = mapper.map(
            listOf(
                scheduledUpdate(brandOrderToken = "bo_scheduled"),
                BrandOrderShipmentUpdate(
                    orderToken = ORDER_TOKEN,
                    brandOrderToken = "bo_processing_delayed",
                    brandToken = BRAND_TOKEN,
                    brandName = BRAND_NAME,
                    brandOrderStateInfo = BrandOrderStateInfoV3(
                        state = BrandOrderClientState.BRAND_PROCESSING_DELAYED,
                    ),
                    expectedDeliveryWindow = DeliveryWindow(
                        startDate = clock.currentDateTime().minusDays(5).millis,
                        windowDays = 0,
                    ),
                ),
                shippedUpdate(
                    brandOrderToken = "bo_shipped",
                    deliveryStart = clock.currentDateTime().plusDays(2).millis,
                ),
            ),
        )

        assertThat(items.map { it.item.orderTracking!!.brandOrderToken })
            .containsExactly("bo_scheduled", "bo_shipped")
    }

    @Test
    fun `preserves canonical brand order status on mapped items`() {
        val items = mapper.map(
            listOf(
                deliveredUpdate(brandOrderToken = "bo_review", changedAt = clock.currentTimeMillis()),
                shippedUpdate(
                    brandOrderToken = "bo_shipped",
                    deliveryStart = clock.currentDateTime().plusDays(2).millis,
                ),
                scheduledUpdate(brandOrderToken = "bo_scheduled"),
            ),
        )

        assertThat(items.map { it.brandOrderStatus }).containsExactly(
            BrandOrderClientState.DELIVERED,
            BrandOrderClientState.SHIPPED,
            BrandOrderClientState.SHIPMENT_SCHEDULED,
        )
    }

    @Test
    fun `ordinary desktop tracking click opens tracking detail modal`() {
        val items = mapper.map(listOf(scheduledUpdate(brandOrderToken = BRAND_ORDER_TOKEN)))

        assertThat(items.single().item.orderTracking!!.onClick).containsExactly(
            Action(
                openModal = OpenModalAction(
                    openOrderTrackingDetailModal = OpenOrderTrackingDetailModal(
                        brandOrderToken = BRAND_ORDER_TOKEN,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `native mobile tracking click navigates to order details`() {
        every { requestInformation.isMobileApp } returns true
        every { requestInformation.userAgent } returns null

        val items = mapper.map(listOf(scheduledUpdate(brandOrderToken = BRAND_ORDER_TOKEN)))

        assertThat(items.single().item.orderTracking!!.onClick).containsExactly(
            Action(
                navigate = NavigateAction(
                    link = "/orders/$ORDER_TOKEN/$BRAND_TOKEN?brandOrderToken=$BRAND_ORDER_TOKEN",
                ),
            ),
        )
    }

    @Test
    fun `iPhone mobile web tracking click navigates to order details`() {
        every { requestInformation.isMobileApp } returns false
        every { requestInformation.userAgent } returns UserAgent.from(IPHONE_SAFARI_USER_AGENT)

        val items = mapper.map(listOf(scheduledUpdate(brandOrderToken = BRAND_ORDER_TOKEN)))

        assertThat(items.single().item.orderTracking!!.onClick).containsExactly(
            Action(
                navigate = NavigateAction(
                    link = "/orders/$ORDER_TOKEN/$BRAND_TOKEN?brandOrderToken=$BRAND_ORDER_TOKEN",
                ),
            ),
        )
    }

    @Test
    fun `Android mobile web tracking click navigates to order details`() {
        every { requestInformation.isMobileApp } returns false
        every { requestInformation.userAgent } returns UserAgent.from(ANDROID_CHROME_USER_AGENT)

        val items = mapper.map(listOf(scheduledUpdate(brandOrderToken = BRAND_ORDER_TOKEN)))

        assertThat(items.single().item.orderTracking!!.onClick).containsExactly(
            Action(
                navigate = NavigateAction(
                    link = "/orders/$ORDER_TOKEN/$BRAND_TOKEN?brandOrderToken=$BRAND_ORDER_TOKEN",
                ),
            ),
        )
    }

    @Test
    fun `delivered today title`() {
        val items = mapper.map(
            listOf(
                deliveredUpdate(
                    brandOrderToken = BRAND_ORDER_TOKEN,
                    changedAt = clock.currentTimeMillis(),
                ),
            ),
        )

        assertThat(items.single().item.orderReview!!.title).isEqualTo(
            stringTranslator.get("orders_page_banner_carousel.title.delivered_today"),
        )
    }

    @Test
    fun `delivered yesterday title`() {
        val items = mapper.map(
            listOf(
                deliveredUpdate(
                    brandOrderToken = BRAND_ORDER_TOKEN,
                    changedAt = clock.currentDateTime().minusDays(1).millis,
                ),
            ),
        )

        assertThat(items.single().item.orderReview!!.title).isEqualTo(
            stringTranslator.get("orders_page_banner_carousel.title.delivered_yesterday"),
        )
    }

    @Test
    fun `delivered on date title`() {
        val items = mapper.map(
            listOf(
                deliveredUpdate(
                    brandOrderToken = BRAND_ORDER_TOKEN,
                    changedAt = clock.currentDateTime().minusDays(4).millis,
                ),
            ),
        )

        assertThat(items.single().item.orderReview!!.title).isEqualTo(
            stringTranslator.get(
                "orders_page_banner_carousel.title.delivered_on_date",
                mapOf("date" to "Jan 11"),
            ),
        )
    }

    @Test
    fun `delivered with null changedAt uses default delivered title`() {
        val items = mapper.map(
            listOf(
                deliveredUpdate(
                    brandOrderToken = BRAND_ORDER_TOKEN,
                    changedAt = null,
                ),
            ),
        )

        assertThat(items.single().item.orderReview!!.title).isEqualTo(
            stringTranslator.get("orders_page_banner_carousel.title.delivered"),
        )
    }

    @Test
    fun `delivered update maps to review item with tracking banner click and review prompt navigation`() {
        val items = mapper.map(
            listOf(
                deliveredUpdate(
                    brandOrderToken = BRAND_ORDER_TOKEN,
                    changedAt = clock.currentDateTime().minusDays(1).millis,
                    productImages = listOf(Image(url = PRODUCT_IMAGE_URL)),
                ),
            ),
        )

        with(items.single().item.orderReview!!) {
            assertThat(brand!!.name).isEqualTo(BRAND_NAME)
            assertThat(brandOrderToken).isEqualTo(BRAND_ORDER_TOKEN)
            assertThat(images.map { it.url }).containsExactly(PRODUCT_IMAGE_URL)
            assertThat(reviewPrompt!!.starCount).isEqualTo(5)
            assertThat(onClick).containsExactly(openOrderTrackingDetailModalAction(BRAND_ORDER_TOKEN))
            assertThat(reviewPrompt!!.onClick).containsExactly(reviewNavigateAction(BRAND_ORDER_TOKEN))
            assertThat(reviewLinks.map { it.rating }).containsExactly(1, 2, 3, 4, 5)
            assertThat(reviewLinks.map { it.onClick }).containsExactly(
                listOf(reviewNavigateAction(brandOrderToken = BRAND_ORDER_TOKEN, rating = 1)),
                listOf(reviewNavigateAction(brandOrderToken = BRAND_ORDER_TOKEN, rating = 2)),
                listOf(reviewNavigateAction(brandOrderToken = BRAND_ORDER_TOKEN, rating = 3)),
                listOf(reviewNavigateAction(brandOrderToken = BRAND_ORDER_TOKEN, rating = 4)),
                listOf(reviewNavigateAction(brandOrderToken = BRAND_ORDER_TOKEN, rating = 5)),
            )
        }
        assertThat(items.single().item.orderTracking).isNull()
    }

    @Test
    fun `native mobile review banner click navigates to order details while review prompt navigates to reviews`() {
        every { requestInformation.isMobileApp } returns true
        every { requestInformation.userAgent } returns null

        val items = mapper.map(
            listOf(
                deliveredUpdate(
                    brandOrderToken = BRAND_ORDER_TOKEN,
                    changedAt = clock.currentDateTime().minusDays(1).millis,
                ),
            ),
        )

        with(items.single().item.orderReview!!) {
            assertThat(onClick).containsExactly(
                Action(
                    navigate = NavigateAction(
                        link = "/orders/$ORDER_TOKEN/$BRAND_TOKEN?brandOrderToken=$BRAND_ORDER_TOKEN",
                    ),
                ),
            )
            assertThat(reviewPrompt!!.onClick).containsExactly(reviewNavigateAction(BRAND_ORDER_TOKEN))
        }
    }

    @Test
    fun `skips updates missing required tokens`() {
        assertThat(
            mapper.map(
                listOf(
                    BrandOrderShipmentUpdate(
                        brandOrderStateInfo = BrandOrderStateInfoV3(state = BrandOrderClientState.SHIPPED),
                    ),
                    BrandOrderShipmentUpdate(
                        brandOrderToken = BRAND_ORDER_TOKEN,
                        brandOrderStateInfo = BrandOrderStateInfoV3(state = BrandOrderClientState.SHIPPED),
                    ),
                    BrandOrderShipmentUpdate(
                        brandOrderToken = BRAND_ORDER_TOKEN,
                        brandOrderStateInfo = BrandOrderStateInfoV3(state = BrandOrderClientState.DELIVERED),
                    ),
                    BrandOrderShipmentUpdate(
                        brandOrderToken = BRAND_ORDER_TOKEN,
                        orderToken = ORDER_TOKEN,
                        brandOrderStateInfo = BrandOrderStateInfoV3(state = BrandOrderClientState.DELIVERED),
                    ),
                ),
            ),
        ).isEmpty()
    }

    private fun brandOrderUpdate(update: BrandOrderShipmentUpdate): BrandOrderUpdate {
        return BrandOrderUpdate(
            brandOrderToken = update.brandOrderToken,
            orderToken = update.orderToken,
            brandToken = update.brandToken,
            brandName = update.brandName,
            brandImage = update.brandImage,
            productOptionImages = update.productOptionImages,
            totalProducts = update.totalProducts,
            stateInfo = update.brandOrderStateInfo,
            expectedDeliveryWindow = update.expectedDeliveryWindow,
        )
    }

    private fun fulfillmentOrderUpdate(
        state: BrandOrderClientState,
        additionalBrandCount: Int? = 2,
        fulfillmentOrderToken: String? = FULFILLMENT_ORDER_TOKEN,
        reviewableBrandOrderTokens: List<String> = listOf("bo_1", "bo_2"),
    ): RecentShipmentUpdate {
        return RecentShipmentUpdate(
            fulfillmentOrder = FulfillmentOrderUpdate(
                fulfillmentOrderToken = fulfillmentOrderToken,
                orderToken = ORDER_TOKEN,
                leadBrandToken = BRAND_TOKEN,
                leadBrandName = BRAND_NAME,
                leadBrandImage = Image(url = BRAND_AVATAR_URL),
                additionalBrandCount = additionalBrandCount,
                productOptionImages = listOf(Image(url = "$PRODUCT_IMAGE_URL/1"), Image(url = "$PRODUCT_IMAGE_URL/2")),
                totalProducts = 6,
                stateInfo = BrandOrderStateInfoV3(state = state),
                isInMultiBrandFaireSourceOrder = true,
                reviewableBrandOrderTokens = reviewableBrandOrderTokens,
            ),
        )
    }

    private fun deliveredUpdate(
        brandOrderToken: String,
        changedAt: Long?,
        productImages: List<Image> = listOf(),
    ): BrandOrderShipmentUpdate {
        return BrandOrderShipmentUpdate(
            orderToken = ORDER_TOKEN,
            brandOrderToken = brandOrderToken,
            brandToken = BRAND_TOKEN,
            brandName = BRAND_NAME,
            brandImage = Image(url = BRAND_AVATAR_URL),
            productOptionImages = productImages,
            totalProducts = productImages.size,
            brandOrderStateInfo = BrandOrderStateInfoV3(
                state = BrandOrderClientState.DELIVERED,
                changedAt = changedAt,
            ),
        )
    }

    private fun shippedUpdate(
        brandOrderToken: String = BRAND_ORDER_TOKEN,
        deliveryStart: Long,
        windowDays: Long = 0,
    ): BrandOrderShipmentUpdate {
        return BrandOrderShipmentUpdate(
            orderToken = ORDER_TOKEN,
            brandOrderToken = brandOrderToken,
            brandToken = BRAND_TOKEN,
            brandName = BRAND_NAME,
            brandOrderStateInfo = BrandOrderStateInfoV3(state = BrandOrderClientState.SHIPPED),
            expectedDeliveryWindow = DeliveryWindow(
                startDate = deliveryStart,
                windowDays = windowDays,
            ),
        )
    }

    private fun scheduledUpdate(brandOrderToken: String): BrandOrderShipmentUpdate {
        return BrandOrderShipmentUpdate(
            orderToken = ORDER_TOKEN,
            brandOrderToken = brandOrderToken,
            brandToken = BRAND_TOKEN,
            brandName = BRAND_NAME,
            brandOrderStateInfo = BrandOrderStateInfoV3(state = BrandOrderClientState.SHIPMENT_SCHEDULED),
            expectedDeliveryWindow = DeliveryWindow(
                startDate = clock.currentDateTime().plusDays(7).millis,
                windowDays = 2,
            ),
        )
    }

    private fun reviewNavigateAction(brandOrderToken: String, rating: Int? = null): Action {
        val link = if (rating == null) {
            "/my-reviews/brand-order/$brandOrderToken"
        } else {
            "/my-reviews/brand-order/$brandOrderToken?rating=$rating"
        }
        return Action(
            navigate = NavigateAction(
                link = link,
            ),
        )
    }

    private fun openOrderTrackingDetailModalAction(brandOrderToken: String): Action {
        return Action(
            openModal = OpenModalAction(
                openOrderTrackingDetailModal = OpenOrderTrackingDetailModal(
                    brandOrderToken = brandOrderToken,
                ),
            ),
        )
    }
}
