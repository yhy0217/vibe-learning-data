package com.faire.layout.orders

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Action
import com.faire.proto.data.BrandOrderStateInfoV3.BrandOrderClientState
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.OpenModalAction
import com.faire.proto.data.OpenModalAction.OpenOrderTrackingDetailModal
import com.faire.proto.data.OrdersPageBannerCarouselComponent.OrderReviewItem
import com.faire.proto.data.OrdersPageBannerCarouselComponent.OrderTrackingItem
import com.faire.proto.data.OrdersPageBannerCarouselComponent.OrdersPageBanner
import com.faire.proto.data.OrdersPageBannerCarouselComponent.OrdersPageBannerCarouselItem
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.RETAILER_ORDER_MANAGEMENT)
internal class OrdersPageCarouselAnalyticsTest {
    @get:Rule
    val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    @Test
    fun `attachItemAnalytics offsets positions when banner is first`() {
        val items = OrdersPageCarouselAnalytics.attachItemAnalytics(
            bannerItem = OrdersPageBannerCarouselItem(banner = sampleBanner()),
            mappedItems = listOf(
                mappedTracking(brandOrderToken = "bo_1", status = BrandOrderClientState.SHIPPED),
                mappedReview(brandOrderToken = "bo_2", status = BrandOrderClientState.DELIVERED),
            ),
            upsellAtStart = true,
        )

        assertThat(items).hasSize(3)
        assertThat(items[0].banner).isNotNull()
        assertThat(itemImpression(items[1]).parameters).containsExactly(
            OrdersPageCarouselAnalytics.ITEM_TYPE_ORDER_TRACKING,
            "1",
            "bo_1",
            BrandOrderClientState.SHIPPED.name,
            "",
            "false",
        )
        assertThat(itemImpression(items[2]).parameters).containsExactly(
            OrdersPageCarouselAnalytics.ITEM_TYPE_ORDER_REVIEW,
            "2",
            "bo_2",
            BrandOrderClientState.DELIVERED.name,
            "",
            "false",
        )
    }

    @Test
    fun `attachItemAnalytics places banner last with zero-based mapped item positions`() {
        val items = OrdersPageCarouselAnalytics.attachItemAnalytics(
            bannerItem = OrdersPageBannerCarouselItem(banner = sampleBanner()),
            mappedItems = listOf(
                mappedTracking(brandOrderToken = "bo_1", status = BrandOrderClientState.SHIPPED),
                mappedReview(brandOrderToken = "bo_2", status = BrandOrderClientState.DELIVERED),
            ),
            upsellAtStart = false,
        )

        assertThat(items).hasSize(3)
        assertThat(items[2].banner).isNotNull()
        assertThat(itemImpression(items[0]).parameters).containsExactly(
            OrdersPageCarouselAnalytics.ITEM_TYPE_ORDER_TRACKING,
            "0",
            "bo_1",
            BrandOrderClientState.SHIPPED.name,
            "",
            "false",
        )
        assertThat(itemImpression(items[1]).parameters).containsExactly(
            OrdersPageCarouselAnalytics.ITEM_TYPE_ORDER_REVIEW,
            "1",
            "bo_2",
            BrandOrderClientState.DELIVERED.name,
            "",
            "false",
        )
    }

    @Test
    fun `attachItemAnalytics starts positions at zero without banner`() {
        val items = OrdersPageCarouselAnalytics.attachItemAnalytics(
            bannerItem = null,
            mappedItems = listOf(
                mappedTracking(brandOrderToken = "bo_track", status = BrandOrderClientState.PROCESSING),
                mappedReview(brandOrderToken = "bo_review", status = BrandOrderClientState.DELIVERED),
            ),
            upsellAtStart = true,
        )

        assertThat(items).hasSize(2)
        assertThat(itemImpression(items[0]).parameters).containsExactly(
            OrdersPageCarouselAnalytics.ITEM_TYPE_ORDER_TRACKING,
            "0",
            "bo_track",
            BrandOrderClientState.PROCESSING.name,
            "",
            "false",
        )
        assertThat(itemImpression(items[1]).parameters).containsExactly(
            OrdersPageCarouselAnalytics.ITEM_TYPE_ORDER_REVIEW,
            "1",
            "bo_review",
            BrandOrderClientState.DELIVERED.name,
            "",
            "false",
        )
    }

    @Test
    fun `attachItemAnalytics preserves navigation and appends tracking and review click actions`() {
        val trackingNavigate = Action(
            openModal = OpenModalAction(
                openOrderTrackingDetailModal = OpenOrderTrackingDetailModal(brandOrderToken = "bo_track"),
            ),
        )
        val reviewNavigate = Action(navigate = NavigateAction(link = "/orders/o_1/b_1"))
        val items = OrdersPageCarouselAnalytics.attachItemAnalytics(
            bannerItem = null,
            mappedItems = listOf(
                mappedTracking(
                    brandOrderToken = "bo_track",
                    status = BrandOrderClientState.SHIPPED,
                    onClick = listOf(trackingNavigate),
                ),
                mappedReview(
                    brandOrderToken = "bo_review",
                    status = BrandOrderClientState.DELIVERED,
                    onClick = listOf(reviewNavigate),
                ),
            ),
            upsellAtStart = true,
        )

        with(items[0].orderTracking!!) {
            assertThat(onClick.first()).isEqualTo(trackingNavigate)
            assertThat(onClick.last().logEvent!!.eventName)
                .isEqualTo(OrdersPageCarouselAnalytics.ITEM_CLICK_EVENT)
            assertThat(onClick.last().logEvent!!.parameters).containsExactly(
                OrdersPageCarouselAnalytics.ITEM_TYPE_ORDER_TRACKING,
                "0",
                "bo_track",
                BrandOrderClientState.SHIPPED.name,
                "",
                "false",
            )
        }
        with(items[1].orderReview!!) {
            assertThat(onClick.first()).isEqualTo(reviewNavigate)
            assertThat(onClick.last().logEvent!!.eventName)
                .isEqualTo(OrdersPageCarouselAnalytics.ITEM_CLICK_EVENT)
            assertThat(onClick.last().logEvent!!.parameters).containsExactly(
                OrdersPageCarouselAnalytics.ITEM_TYPE_ORDER_REVIEW,
                "1",
                "bo_review",
                BrandOrderClientState.DELIVERED.name,
                "",
                "false",
            )
        }
    }

    @Test
    fun `attachItemAnalytics uses canonical brand order status and unknown when null`() {
        val delayed = OrdersPageCarouselAnalytics.attachItemAnalytics(
            bannerItem = null,
            mappedItems = listOf(
                mappedTracking(
                    brandOrderToken = "bo_delayed",
                    status = BrandOrderClientState.BRAND_SHIPPING_DELAYED,
                    title = "Delayed in transit",
                ),
            ),
            upsellAtStart = true,
        )
        val unknown = OrdersPageCarouselAnalytics.attachItemAnalytics(
            bannerItem = null,
            mappedItems = listOf(
                mappedTracking(brandOrderToken = "bo_null", status = null),
            ),
            upsellAtStart = true,
        )

        assertThat(itemImpression(delayed.single()).parameters).containsExactly(
            OrdersPageCarouselAnalytics.ITEM_TYPE_ORDER_TRACKING,
            "0",
            "bo_delayed",
            BrandOrderClientState.BRAND_SHIPPING_DELAYED.name,
            "",
            "false",
        )
        assertThat(itemImpression(delayed.single()).parameters).doesNotContain("Delayed in transit")
        assertThat(itemImpression(unknown.single()).parameters).containsExactly(
            OrdersPageCarouselAnalytics.ITEM_TYPE_ORDER_TRACKING,
            "0",
            "bo_null",
            BrandOrderClientState.BRAND_ORDER_CLIENT_STATE_UNKNOWN.name,
            "",
            "false",
        )
    }

    @Test
    fun `attachItemAnalytics does not add carousel item events to conductor banners`() {
        val existingView = Action(navigate = NavigateAction(link = "/existing-view"))
        val existingClick = Action(navigate = NavigateAction(link = "/existing-click"))
        val banner = OrdersPageBannerCarouselItem(
            banner = OrdersPageBanner(
                inlineImage = OrdersPageBanner.InlineImageBanner(
                    title = "Invite your team",
                    onView = listOf(existingView),
                    onClick = listOf(existingClick),
                ),
            ),
        )

        val items = OrdersPageCarouselAnalytics.attachItemAnalytics(
            bannerItem = banner,
            mappedItems = listOf(
                mappedTracking(brandOrderToken = "bo_1", status = BrandOrderClientState.SHIPPED),
            ),
            upsellAtStart = true,
        )

        with(items.first().banner!!.inlineImage!!) {
            assertThat(onView).containsExactly(existingView)
            assertThat(onClick).containsExactly(existingClick)
            assertThat(onView.mapNotNull { it.logEvent?.eventName })
                .doesNotContain(OrdersPageCarouselAnalytics.ITEM_IMPRESSION_EVENT)
            assertThat(onClick.mapNotNull { it.logEvent?.eventName })
                .doesNotContain(OrdersPageCarouselAnalytics.ITEM_CLICK_EVENT)
        }
        assertThat(items[1].orderTracking!!.onView.mapNotNull { it.logEvent?.eventName })
            .containsExactly(OrdersPageCarouselAnalytics.ITEM_IMPRESSION_EVENT)
    }

    @Test
    fun `attachItemAnalytics appends review star click after each rated review link navigation`() {
        val reviewLinks = (1..5).map { rating ->
            OrderReviewItem.ReviewLink(
                rating = rating,
                onClick = listOf(Action(navigate = NavigateAction(link = "/my-reviews?rating=$rating"))),
            )
        }
        val items = OrdersPageCarouselAnalytics.attachItemAnalytics(
            bannerItem = OrdersPageBannerCarouselItem(banner = sampleBanner()),
            mappedItems = listOf(
                OrdersPageCarouselMappedItem(
                    item = OrdersPageBannerCarouselItem(
                        orderReview = OrderReviewItem(
                            title = "Delivered today",
                            brandOrderToken = "bo_stars",
                            reviewLinks = reviewLinks,
                        ),
                    ),
                    brandOrderStatus = null,
                    fulfillmentOrderToken = null,
                    isInMultiBrandFaireSourceOrder = false,
                ),
            ),
            upsellAtStart = true,
        )

        val assembledLinks = items[1].orderReview!!.reviewLinks
        assertThat(assembledLinks).hasSize(5)
        for ((index, reviewLink) in assembledLinks.withIndex()) {
            val rating = index + 1
            assertThat(reviewLink.onClick).hasSize(2)
            assertThat(reviewLink.onClick.first()).isEqualTo(reviewLinks[index].onClick.single())
            with(reviewLink.onClick.last().logEvent!!) {
                assertThat(eventName).isEqualTo(OrdersPageCarouselAnalytics.REVIEW_STAR_CLICK_EVENT)
                assertThat(parameters).containsExactly(
                    "1",
                    "bo_stars",
                    BrandOrderClientState.BRAND_ORDER_CLIENT_STATE_UNKNOWN.name,
                    rating.toString(),
                    "",
                    "false",
                )
            }
        }
    }

    @Test
    fun `attachItemAnalytics leaves rating-less review links and review prompt unchanged and skips star on card click`() {
        val reviewPromptClick = Action(navigate = NavigateAction(link = "/my-reviews/brand-order/bo_review"))
        val ratedLinkClick = Action(navigate = NavigateAction(link = "/my-reviews/brand-order/bo_review?rating=3"))
        val ratingLessLinkClick = Action(navigate = NavigateAction(link = "/my-reviews/brand-order/bo_review"))
        val cardClick = Action(navigate = NavigateAction(link = "/card"))
        val items = OrdersPageCarouselAnalytics.attachItemAnalytics(
            bannerItem = null,
            mappedItems = listOf(
                OrdersPageCarouselMappedItem(
                    item = OrdersPageBannerCarouselItem(
                        orderReview = OrderReviewItem(
                            title = "Delivered today",
                            brandOrderToken = "bo_review",
                            onClick = listOf(cardClick),
                            reviewPrompt = OrderReviewItem.ReviewPrompt(
                                starCount = 5,
                                onClick = listOf(reviewPromptClick),
                            ),
                            reviewLinks = listOf(
                                OrderReviewItem.ReviewLink(
                                    rating = 3,
                                    onClick = listOf(ratedLinkClick),
                                ),
                                OrderReviewItem.ReviewLink(
                                    onClick = listOf(ratingLessLinkClick),
                                ),
                            ),
                        ),
                    ),
                    brandOrderStatus = BrandOrderClientState.DELIVERED,
                    fulfillmentOrderToken = null,
                    isInMultiBrandFaireSourceOrder = false,
                ),
            ),
            upsellAtStart = true,
        )

        with(items.single().orderReview!!) {
            assertThat(reviewPrompt!!.onClick).containsExactly(reviewPromptClick)
            assertThat(reviewLinks[1].onClick).containsExactly(ratingLessLinkClick)
            assertThat(reviewLinks[0].onClick.first()).isEqualTo(ratedLinkClick)
            assertThat(reviewLinks[0].onClick.last().logEvent!!.eventName)
                .isEqualTo(OrdersPageCarouselAnalytics.REVIEW_STAR_CLICK_EVENT)
            assertThat(onClick.first()).isEqualTo(cardClick)
            assertThat(onClick.mapNotNull { it.logEvent?.eventName }).containsExactly(
                OrdersPageCarouselAnalytics.ITEM_CLICK_EVENT,
            )
            assertThat(reviewPrompt!!.onClick.mapNotNull { it.logEvent?.eventName })
                .doesNotContain(OrdersPageCarouselAnalytics.REVIEW_STAR_CLICK_EVENT)
            assertThat(reviewLinks[1].onClick.mapNotNull { it.logEvent?.eventName })
                .doesNotContain(OrdersPageCarouselAnalytics.REVIEW_STAR_CLICK_EVENT)
        }
    }

    @Test
    fun `item events log the fulfillment order token and multi-brand flag`() {
        val items = OrdersPageCarouselAnalytics.attachItemAnalytics(
            bannerItem = null,
            mappedItems = listOf(
                mappedTracking(brandOrderToken = null, status = BrandOrderClientState.SHIPPED).copy(
                    fulfillmentOrderToken = "fo_1",
                    isInMultiBrandFaireSourceOrder = true,
                ),
                mappedTracking(brandOrderToken = "bo_multi_brand", status = BrandOrderClientState.SHIPPED).copy(
                    isInMultiBrandFaireSourceOrder = true,
                ),
            ),
            upsellAtStart = true,
        )

        with(items[0].orderTracking!!) {
            assertThat(itemImpression(items[0]).parameters).containsExactly(
                OrdersPageCarouselAnalytics.ITEM_TYPE_ORDER_TRACKING,
                "0",
                "",
                BrandOrderClientState.SHIPPED.name,
                "fo_1",
                "true",
            )
            assertThat(onClick.single().logEvent!!.parameters).isEqualTo(itemImpression(items[0]).parameters)
        }
        assertThat(itemImpression(items[1]).parameters).containsExactly(
            OrdersPageCarouselAnalytics.ITEM_TYPE_ORDER_TRACKING,
            "1",
            "bo_multi_brand",
            BrandOrderClientState.SHIPPED.name,
            "",
            "true",
        )
    }

    @Test
    fun `review star events log the fulfillment order token and multi-brand flag`() {
        val starClick = Action(navigate = NavigateAction(link = "/orders/o_1/source/fo_1/reviews"))
        val items = OrdersPageCarouselAnalytics.attachItemAnalytics(
            bannerItem = null,
            mappedItems = listOf(
                OrdersPageCarouselMappedItem(
                    item = OrdersPageBannerCarouselItem(
                        orderReview = OrderReviewItem(
                            title = "Delivered today",
                            brandOrderToken = null,
                            reviewLinks = listOf(OrderReviewItem.ReviewLink(rating = 4, onClick = listOf(starClick))),
                        ),
                    ),
                    brandOrderStatus = BrandOrderClientState.DELIVERED,
                    fulfillmentOrderToken = "fo_1",
                    isInMultiBrandFaireSourceOrder = true,
                ),
            ),
            upsellAtStart = true,
        )

        val onClick = items.single().orderReview!!.reviewLinks.single().onClick
        assertThat(onClick.first()).isEqualTo(starClick)
        with(onClick.last().logEvent!!) {
            assertThat(eventName).isEqualTo(OrdersPageCarouselAnalytics.REVIEW_STAR_CLICK_EVENT)
            assertThat(parameters).containsExactly(
                "0",
                "",
                BrandOrderClientState.DELIVERED.name,
                "4",
                "fo_1",
                "true",
            )
        }
    }

    private fun itemImpression(item: OrdersPageBannerCarouselItem): LoggingAction =
        (item.orderTracking?.onView ?: item.orderReview!!.onView)
            .single { it.logEvent?.eventName == OrdersPageCarouselAnalytics.ITEM_IMPRESSION_EVENT }
            .logEvent!!

    private fun mappedTracking(
        brandOrderToken: String?,
        status: BrandOrderClientState?,
        title: String = "Arriving tomorrow",
        onClick: List<Action> = listOf(),
    ): OrdersPageCarouselMappedItem {
        return OrdersPageCarouselMappedItem(
            item = OrdersPageBannerCarouselItem(
                orderTracking = OrderTrackingItem(
                    title = title,
                    brandOrderToken = brandOrderToken,
                    onClick = onClick,
                ),
            ),
            brandOrderStatus = status,
            fulfillmentOrderToken = null,
            isInMultiBrandFaireSourceOrder = false,
        )
    }

    private fun mappedReview(
        brandOrderToken: String,
        status: BrandOrderClientState?,
        onClick: List<Action> = listOf(),
    ): OrdersPageCarouselMappedItem {
        return OrdersPageCarouselMappedItem(
            item = OrdersPageBannerCarouselItem(
                orderReview = OrderReviewItem(
                    title = "Delivered today",
                    brandOrderToken = brandOrderToken,
                    onClick = onClick,
                ),
            ),
            brandOrderStatus = status,
            fulfillmentOrderToken = null,
            isInMultiBrandFaireSourceOrder = false,
        )
    }

    private fun sampleBanner(): OrdersPageBanner {
        return OrdersPageBanner(
            inlineImage = OrdersPageBanner.InlineImageBanner(
                title = "Invite your team",
                buttonLabel = "Invite",
            ),
        )
    }
}
