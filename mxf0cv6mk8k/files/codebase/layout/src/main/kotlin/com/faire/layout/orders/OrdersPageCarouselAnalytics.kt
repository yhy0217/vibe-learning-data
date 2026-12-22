package com.faire.layout.orders

import com.faire.proto.data.Action
import com.faire.proto.data.BrandOrderStateInfoV3.BrandOrderClientState
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.OrdersPageBannerCarouselComponent.OrderReviewItem
import com.faire.proto.data.OrdersPageBannerCarouselComponent.OrdersPageBannerCarouselItem

internal object OrdersPageCarouselAnalytics {
    const val ITEM_IMPRESSION_EVENT =
        "orders-orders_page_banner_carousel_item-action_category_impression"
    const val ITEM_CLICK_EVENT =
        "orders-orders_page_banner_carousel_item-action_category_click"
    const val REVIEW_STAR_CLICK_EVENT =
        "orders-orders_page_banner_carousel_review_star-action_category_click"

    const val ITEM_TYPE_ORDER_TRACKING = "order_tracking"
    const val ITEM_TYPE_ORDER_REVIEW = "order_review"

    fun attachItemAnalytics(
        bannerItem: OrdersPageBannerCarouselItem?,
        mappedItems: List<OrdersPageCarouselMappedItem>,
        upsellAtStart: Boolean,
    ): List<OrdersPageBannerCarouselItem> {
        val positionOffset = if (bannerItem != null && upsellAtStart) 1 else 0
        val analyticsItems = mappedItems.mapIndexed { index, mappedItem ->
            withItemAnalytics(
                mappedItem = mappedItem,
                position = index + positionOffset,
            )
        }
        return if (upsellAtStart) {
            listOfNotNull(bannerItem) + analyticsItems
        } else {
            analyticsItems + listOfNotNull(bannerItem)
        }
    }

    private fun withItemAnalytics(
        mappedItem: OrdersPageCarouselMappedItem,
        position: Int,
    ): OrdersPageBannerCarouselItem {
        val orderTracking = mappedItem.item.orderTracking
        if (orderTracking != null) {
            val loggingActions = itemLoggingActions(
                itemType = ITEM_TYPE_ORDER_TRACKING,
                position = position,
                brandOrderToken = orderTracking.brandOrderToken,
                brandOrderStatus = mappedItem.brandOrderStatus,
                fulfillmentOrderToken = mappedItem.fulfillmentOrderToken,
                isInMultiBrandFaireSourceOrder = mappedItem.isInMultiBrandFaireSourceOrder,
            )
            return OrdersPageBannerCarouselItem(
                orderTracking = orderTracking.copy(
                    onView = orderTracking.onView + loggingActions.impression,
                    onClick = orderTracking.onClick + loggingActions.click,
                ),
            )
        }

        val orderReview = mappedItem.item.orderReview
        if (orderReview != null) {
            val loggingActions = itemLoggingActions(
                itemType = ITEM_TYPE_ORDER_REVIEW,
                position = position,
                brandOrderToken = orderReview.brandOrderToken,
                brandOrderStatus = mappedItem.brandOrderStatus,
                fulfillmentOrderToken = mappedItem.fulfillmentOrderToken,
                isInMultiBrandFaireSourceOrder = mappedItem.isInMultiBrandFaireSourceOrder,
            )
            return OrdersPageBannerCarouselItem(
                orderReview = orderReview.copy(
                    onView = orderReview.onView + loggingActions.impression,
                    onClick = orderReview.onClick + loggingActions.click,
                    reviewLinks = orderReview.reviewLinks.map { reviewLink ->
                        withReviewStarClick(
                            reviewLink = reviewLink,
                            position = position,
                            brandOrderToken = orderReview.brandOrderToken,
                            brandOrderStatus = mappedItem.brandOrderStatus,
                            fulfillmentOrderToken = mappedItem.fulfillmentOrderToken,
                            isInMultiBrandFaireSourceOrder = mappedItem.isInMultiBrandFaireSourceOrder,
                        )
                    },
                ),
            )
        }

        return mappedItem.item
    }

    private fun withReviewStarClick(
        reviewLink: OrderReviewItem.ReviewLink,
        position: Int,
        brandOrderToken: String?,
        brandOrderStatus: BrandOrderClientState?,
        fulfillmentOrderToken: String?,
        isInMultiBrandFaireSourceOrder: Boolean,
    ): OrderReviewItem.ReviewLink {
        val rating = reviewLink.rating ?: return reviewLink
        return reviewLink.copy(
            onClick = reviewLink.onClick + Action(
                logEvent = LoggingAction(
                    eventName = REVIEW_STAR_CLICK_EVENT,
                    parameters = listOf(
                        position.toString(),
                        brandOrderToken.orEmpty(),
                        canonicalBrandOrderStatus(brandOrderStatus),
                        rating.toString(),
                        fulfillmentOrderToken.orEmpty(),
                        isInMultiBrandFaireSourceOrder.toString(),
                    ),
                ),
            ),
        )
    }

    private fun itemLoggingActions(
        itemType: String,
        position: Int,
        brandOrderToken: String?,
        brandOrderStatus: BrandOrderClientState?,
        fulfillmentOrderToken: String?,
        isInMultiBrandFaireSourceOrder: Boolean,
    ): ItemLoggingActions {
        val parameters = listOf(
            itemType,
            position.toString(),
            brandOrderToken.orEmpty(),
            canonicalBrandOrderStatus(brandOrderStatus),
            fulfillmentOrderToken.orEmpty(),
            isInMultiBrandFaireSourceOrder.toString(),
        )
        return ItemLoggingActions(
            impression = Action(
                logEvent = LoggingAction(
                    eventName = ITEM_IMPRESSION_EVENT,
                    parameters = parameters,
                ),
            ),
            click = Action(
                logEvent = LoggingAction(
                    eventName = ITEM_CLICK_EVENT,
                    parameters = parameters,
                ),
            ),
        )
    }

    private fun canonicalBrandOrderStatus(brandOrderStatus: BrandOrderClientState?): String =
        brandOrderStatus?.name ?: BrandOrderClientState.BRAND_ORDER_CLIENT_STATE_UNKNOWN.name

    private data class ItemLoggingActions(
        val impression: Action,
        val click: Action,
    )
}
