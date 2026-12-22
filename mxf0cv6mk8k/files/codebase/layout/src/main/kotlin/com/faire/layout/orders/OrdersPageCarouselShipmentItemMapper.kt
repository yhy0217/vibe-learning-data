package com.faire.layout.orders

import com.faire.common.DateTimes
import com.faire.common.UrlFactory
import com.faire.common.getRelative
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.time.Clock
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.StringTranslator
import com.faire.proto.data.Action
import com.faire.proto.data.BrandOrderStateInfoV3
import com.faire.proto.data.BrandOrderStateInfoV3.BrandOrderClientState
import com.faire.proto.data.DeliveryWindow
import com.faire.proto.data.Image
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.OrdersPageBannerCarouselComponent.BrandIdentity
import com.faire.proto.data.OrdersPageBannerCarouselComponent.OrderReviewItem
import com.faire.proto.data.OrdersPageBannerCarouselComponent.OrderTrackingItem
import com.faire.proto.data.OrdersPageBannerCarouselComponent.OrdersPageBannerCarouselItem
import com.faire.proto.data.RecentBrandOrderShipmentUpdatesResponse.BrandOrderShipmentUpdate
import com.faire.proto.data.RecentShipmentUpdatesResponse.BrandOrderUpdate
import com.faire.proto.data.RecentShipmentUpdatesResponse.FulfillmentOrderUpdate
import com.faire.proto.data.RecentShipmentUpdatesResponse.RecentShipmentUpdate
import com.faire.proto.data.ServerColor
import com.faire.proto.slate.foundations.Color
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.joda.time.Days
import java.time.Duration

private const val MAX_VISIBLE_PRODUCT_IMAGES = 2
private const val POINT_ARRIVAL_TITLE_MAX_WINDOW_DAYS = 1L
private const val REVIEW_STAR_COUNT = 5
private val DELAYED_TITLE_COLOR = ServerColor(slateColor = Color.MESSAGE_TEXT_CRITICAL)

@Singleton
@TagProductArea(ProductArea.RETAILER_ORDER_MANAGEMENT)
internal class OrdersPageCarouselShipmentItemMapper @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val dateFormatter: DateFormatter,
    private val clock: Clock,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
) {
    fun map(shipmentUpdates: List<BrandOrderShipmentUpdate>): List<OrdersPageCarouselMappedItem> {
        return mapCards(shipmentUpdates.map { update -> toCard(update) })
    }

    fun mapV2(shipmentUpdates: List<RecentShipmentUpdate>): List<OrdersPageCarouselMappedItem> {
        val cards = shipmentUpdates.mapNotNull { update ->
            val brandOrder = update.brandOrder
            val fulfillmentOrder = update.fulfillmentOrder
            when {
                brandOrder != null -> toCard(brandOrder)
                fulfillmentOrder != null -> toCard(fulfillmentOrder)
                else -> null
            }
        }
        return mapCards(cards)
    }

    private fun mapCards(cards: List<ShipmentCard>): List<OrdersPageCarouselMappedItem> {
        if (cards.isEmpty()) {
            return listOf()
        }

        val requestInformation = requestInformationProvider.getIfInScope()
        val timeZone = DateTimes.forTimeZoneSafe(requestInformation?.timeZone)
        val isMobileAppOrMobileWeb = OrdersPageOrderTrackingClickActionResolver.isMobileAppOrMobileWeb(
            requestInformation,
        )

        return cards.mapNotNull { card ->
            mapCard(
                card = card,
                timeZone = timeZone,
                isMobileAppOrMobileWeb = isMobileAppOrMobileWeb,
            )
        }
    }

    private fun toCard(update: BrandOrderShipmentUpdate): ShipmentCard {
        return ShipmentCard(
            trackedOrder = update.brandOrderToken?.let { TrackedOrder.BrandOrder(it) },
            orderToken = update.orderToken,
            brandToken = update.brandToken,
            brandName = update.brandName,
            brandImage = update.brandImage,
            productOptionImages = update.productOptionImages,
            totalProducts = update.totalProducts,
            stateInfo = update.brandOrderStateInfo,
            expectedDeliveryWindow = update.expectedDeliveryWindow,
            additionalBrandCount = null,
            isInMultiBrandFaireSourceOrder = false,
        )
    }

    private fun toCard(update: BrandOrderUpdate): ShipmentCard {
        return ShipmentCard(
            trackedOrder = update.brandOrderToken?.let { TrackedOrder.BrandOrder(it) },
            orderToken = update.orderToken,
            brandToken = update.brandToken,
            brandName = update.brandName,
            brandImage = update.brandImage,
            productOptionImages = update.productOptionImages,
            totalProducts = update.totalProducts,
            stateInfo = update.stateInfo,
            expectedDeliveryWindow = update.expectedDeliveryWindow,
            additionalBrandCount = null,
            isInMultiBrandFaireSourceOrder = update.isInMultiBrandFaireSourceOrder == true,
        )
    }

    private fun toCard(update: FulfillmentOrderUpdate): ShipmentCard {
        return ShipmentCard(
            trackedOrder = update.fulfillmentOrderToken?.let { fulfillmentOrderToken ->
                TrackedOrder.FulfillmentOrder(
                    fulfillmentOrderToken = fulfillmentOrderToken,
                    reviewableBrandOrderTokens = update.reviewableBrandOrderTokens,
                )
            },
            orderToken = update.orderToken,
            brandToken = update.leadBrandToken,
            brandName = update.leadBrandName,
            brandImage = update.leadBrandImage,
            productOptionImages = update.productOptionImages,
            totalProducts = update.totalProducts,
            stateInfo = update.stateInfo,
            expectedDeliveryWindow = update.expectedDeliveryWindow,
            additionalBrandCount = update.additionalBrandCount,
            isInMultiBrandFaireSourceOrder = update.isInMultiBrandFaireSourceOrder == true,
        )
    }

    private fun mapCard(
        card: ShipmentCard,
        timeZone: DateTimeZone,
        isMobileAppOrMobileWeb: Boolean,
    ): OrdersPageCarouselMappedItem? {
        val trackedOrder = card.trackedOrder ?: return null
        val clientState = card.stateInfo?.state
        if (clientState == BrandOrderClientState.BRAND_PROCESSING_DELAYED) {
            return null
        }

        return if (clientState == BrandOrderClientState.DELIVERED) {
            mapReviewItem(
                card = card,
                trackedOrder = trackedOrder,
                brandOrderStatus = clientState,
                timeZone = timeZone,
                isMobileAppOrMobileWeb = isMobileAppOrMobileWeb,
            )
        } else {
            mapTrackingItem(
                card = card,
                trackedOrder = trackedOrder,
                clientState = clientState,
                timeZone = timeZone,
                isMobileAppOrMobileWeb = isMobileAppOrMobileWeb,
            )
        }
    }

    private fun mapReviewItem(
        card: ShipmentCard,
        trackedOrder: TrackedOrder,
        brandOrderStatus: BrandOrderClientState?,
        timeZone: DateTimeZone,
        isMobileAppOrMobileWeb: Boolean,
    ): OrdersPageCarouselMappedItem? {
        val orderToken = card.orderToken ?: return null
        val brandToken = card.brandToken ?: return null
        return OrdersPageCarouselMappedItem(
            item = OrdersPageBannerCarouselItem(
                orderReview = OrderReviewItem(
                    title = buildDeliveredTitle(
                        deliveredAtMillis = card.stateInfo?.changedAt,
                        timeZone = timeZone,
                    ),
                    brand = buildBrandIdentity(card),
                    reviewPrompt = OrderReviewItem.ReviewPrompt(
                        starCount = REVIEW_STAR_COUNT,
                        onClick = reviewNavigateActions(
                            reviewLink(trackedOrder = trackedOrder, orderToken = orderToken, rating = null),
                        ),
                    ),
                    brandOrderToken = brandOrderTokenOf(trackedOrder),
                    onClick = resolveClickActions(
                        card = card,
                        trackedOrder = trackedOrder,
                        orderToken = orderToken,
                        brandToken = brandToken,
                        isMobileAppOrMobileWeb = isMobileAppOrMobileWeb,
                    ),
                    images = visibleProductImages(card.productOptionImages),
                    reviewLinks = buildReviewLinks(trackedOrder = trackedOrder, orderToken = orderToken),
                ),
            ),
            brandOrderStatus = brandOrderStatus,
            fulfillmentOrderToken = fulfillmentOrderTokenOf(trackedOrder),
            isInMultiBrandFaireSourceOrder = card.isInMultiBrandFaireSourceOrder,
        )
    }

    private fun mapTrackingItem(
        card: ShipmentCard,
        trackedOrder: TrackedOrder,
        clientState: BrandOrderClientState?,
        timeZone: DateTimeZone,
        isMobileAppOrMobileWeb: Boolean,
    ): OrdersPageCarouselMappedItem? {
        val orderToken = card.orderToken ?: return null
        val brandToken = card.brandToken ?: return null
        val titleAndColor = resolveTrackingTitle(
            card = card,
            clientState = clientState,
            timeZone = timeZone,
        )
        val productImages = visibleProductImages(card.productOptionImages)
        val totalProducts = card.totalProducts ?: productImages.size
        val overflowCount = (totalProducts - productImages.size).coerceAtLeast(0)

        return OrdersPageCarouselMappedItem(
            item = OrdersPageBannerCarouselItem(
                orderTracking = OrderTrackingItem(
                    title = titleAndColor.title,
                    titleColor = titleAndColor.titleColor,
                    brand = buildBrandIdentity(card),
                    productPile = OrderTrackingItem.ProductPile(
                        images = productImages,
                        overflowCount = overflowCount.takeIf { it > 0 },
                    ),
                    brandOrderToken = brandOrderTokenOf(trackedOrder),
                    onClick = resolveClickActions(
                        card = card,
                        trackedOrder = trackedOrder,
                        orderToken = orderToken,
                        brandToken = brandToken,
                        isMobileAppOrMobileWeb = isMobileAppOrMobileWeb,
                    ),
                ),
            ),
            brandOrderStatus = clientState,
            fulfillmentOrderToken = fulfillmentOrderTokenOf(trackedOrder),
            isInMultiBrandFaireSourceOrder = card.isInMultiBrandFaireSourceOrder,
        )
    }

    private fun resolveTrackingTitle(
        card: ShipmentCard,
        clientState: BrandOrderClientState?,
        timeZone: DateTimeZone,
    ): TitleAndColor {
        val today = startOfDayInZone(clock.currentTimeMillis(), timeZone)
        return when {
            clientState == BrandOrderClientState.BRAND_SHIPPING_DELAYED &&
                isEstimatedDeliveryPast(card.expectedDeliveryWindow) -> {
                TitleAndColor(
                    title = stringTranslator.get("orders_page_banner_carousel.title.shipment_delayed"),
                    titleColor = DELAYED_TITLE_COLOR,
                )
            }
            clientState == BrandOrderClientState.SHIPMENT_SCHEDULED -> {
                TitleAndColor(
                    title = stringTranslator.get("orders_page_banner_carousel.title.shipment_scheduled"),
                )
            }
            else -> {
                TitleAndColor(
                    title = buildArrivingTitle(
                        estimatedDeliveryWindow = card.expectedDeliveryWindow,
                        today = today,
                        timeZone = timeZone,
                    ),
                )
            }
        }
    }

    private fun buildDeliveredTitle(
        deliveredAtMillis: Long?,
        timeZone: DateTimeZone,
    ): String {
        if (deliveredAtMillis == null) {
            return stringTranslator.get("orders_page_banner_carousel.title.delivered")
        }
        val today = startOfDayInZone(clock.currentTimeMillis(), timeZone)
        val deliveredAt = startOfDayInZone(deliveredAtMillis, timeZone)
        return when (Days.daysBetween(deliveredAt, today).days) {
            0 -> stringTranslator.get("orders_page_banner_carousel.title.delivered_today")
            1 -> stringTranslator.get("orders_page_banner_carousel.title.delivered_yesterday")
            else -> stringTranslator.get(
                "orders_page_banner_carousel.title.delivered_on_date",
                mapOf(
                    "date" to dateFormatter.format(deliveredAt, FaireDateFormat.SHORT_DATE),
                ),
            )
        }
    }

    private fun buildArrivingTitle(
        estimatedDeliveryWindow: DeliveryWindow?,
        today: DateTime,
        timeZone: DateTimeZone,
    ): String {
        val startDateMillis = estimatedDeliveryWindow?.startDate
            ?: return stringTranslator.get("orders_page_banner_carousel.title.in_transit")
        val arrivalStart = startOfDayInZone(startDateMillis, timeZone)
        val windowDays = estimatedDeliveryWindow.windowDays ?: 0L
        if (windowDays > POINT_ARRIVAL_TITLE_MAX_WINDOW_DAYS) {
            val arrivalEnd = arrivalStart.plusDays(windowDays.toInt())
            return if (today.isAfter(arrivalEnd)) {
                stringTranslator.get("orders_page_banner_carousel.title.in_transit")
            } else {
                stringTranslator.get(
                    "orders_page_banner_carousel.title.arriving_by_date",
                    mapOf(
                        "date" to dateFormatter.format(arrivalEnd, FaireDateFormat.SHORT_DATE),
                    ),
                )
            }
        }
        val daysUntil = Days.daysBetween(today, arrivalStart).days
        return when {
            daysUntil < 0 -> stringTranslator.get("orders_page_banner_carousel.title.in_transit")
            daysUntil == 0 -> stringTranslator.get("orders_page_banner_carousel.title.arriving_today")
            daysUntil == 1 -> stringTranslator.get("orders_page_banner_carousel.title.arriving_tomorrow")
            else -> stringTranslator.get(
                "orders_page_banner_carousel.title.arriving_on_date",
                mapOf(
                    "date" to dateFormatter.format(arrivalStart, FaireDateFormat.SHORT_DATE),
                ),
            )
        }
    }

    private fun buildBrandIdentity(card: ShipmentCard): BrandIdentity {
        return BrandIdentity(
            avatar = card.brandImage,
            name = card.brandName,
            brandToken = card.brandToken,
            additionalBrandsLabel = card.additionalBrandCount?.takeIf { it > 0 }?.let { count ->
                stringTranslator.get(
                    "orders_page_banner_carousel.brand.additional_brands",
                    mapOf("count" to count),
                )
            },
        )
    }

    private fun visibleProductImages(images: List<Image>): List<Image> {
        return images.asSequence()
            .filter { !it.url.isNullOrBlank() }
            .distinctBy { it.url }
            .take(MAX_VISIBLE_PRODUCT_IMAGES)
            .toList()
    }

    private fun resolveClickActions(
        card: ShipmentCard,
        trackedOrder: TrackedOrder,
        orderToken: String,
        brandToken: String,
        isMobileAppOrMobileWeb: Boolean,
    ): List<Action> = when (trackedOrder) {
        is TrackedOrder.BrandOrder -> OrdersPageOrderTrackingClickActionResolver.resolveBrandOrder(
            brandOrderToken = trackedOrder.brandOrderToken,
            mobileLink = if (card.isInMultiBrandFaireSourceOrder) {
                faireSourceOrderDetailsLink(orderToken)
            } else {
                brandOrderDetailsLink(
                    orderToken = orderToken,
                    brandToken = brandToken,
                    brandOrderToken = trackedOrder.brandOrderToken,
                )
            },
            isMobileAppOrMobileWeb = isMobileAppOrMobileWeb,
        )
        is TrackedOrder.FulfillmentOrder -> OrdersPageOrderTrackingClickActionResolver.resolveFulfillmentOrder(
            fulfillmentOrderToken = trackedOrder.fulfillmentOrderToken,
            orderToken = orderToken,
            mobileLink = faireSourceOrderDetailsLink(orderToken),
            isMobileAppOrMobileWeb = isMobileAppOrMobileWeb,
        )
    }

    private fun faireSourceOrderDetailsLink(orderToken: String): String =
        urlFactory().faireSourceOrderDetails(orderToken.toToken()).getRelative()

    private fun brandOrderDetailsLink(orderToken: String, brandToken: String, brandOrderToken: String): String =
        "/orders/$orderToken/$brandToken?brandOrderToken=$brandOrderToken"

    private fun buildReviewLinks(trackedOrder: TrackedOrder, orderToken: String): List<OrderReviewItem.ReviewLink> {
        return (1..REVIEW_STAR_COUNT).map { rating ->
            OrderReviewItem.ReviewLink(
                rating = rating,
                onClick = reviewNavigateActions(
                    reviewLink(trackedOrder = trackedOrder, orderToken = orderToken, rating = rating),
                ),
            )
        }
    }

    private fun reviewLink(
        trackedOrder: TrackedOrder,
        orderToken: String,
        rating: Int?,
    ): String = when (trackedOrder) {
        is TrackedOrder.BrandOrder -> if (rating == null) {
            "/my-reviews/brand-order/${trackedOrder.brandOrderToken}"
        } else {
            "/my-reviews/brand-order/${trackedOrder.brandOrderToken}?rating=$rating"
        }
        is TrackedOrder.FulfillmentOrder -> faireSourceReviewsLink(trackedOrder = trackedOrder, orderToken = orderToken)
    }

    private fun faireSourceReviewsLink(trackedOrder: TrackedOrder.FulfillmentOrder, orderToken: String): String {
        val reviewsUrl = urlFactory().faireSourceFulfillmentOrderReviews(
            orderToken = orderToken.toToken(),
            fulfillmentOrderToken = trackedOrder.fulfillmentOrderToken.toToken(),
        )
        if (trackedOrder.reviewableBrandOrderTokens.isEmpty()) {
            return reviewsUrl.getRelative()
        }
        return reviewsUrl.newBuilder()
            .addEncodedQueryParameter("brandOrderTokens", trackedOrder.reviewableBrandOrderTokens.joinToString(","))
            .build()
            .getRelative()
    }

    private fun urlFactory(): UrlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)

    private fun reviewNavigateActions(link: String): List<Action> {
        return listOf(
            Action(
                navigate = NavigateAction(
                    link = link,
                ),
            ),
        )
    }

    private fun isEstimatedDeliveryPast(estimatedDeliveryWindow: DeliveryWindow?): Boolean {
        val startDate = estimatedDeliveryWindow?.startDate ?: return false
        val windowDays = estimatedDeliveryWindow.windowDays ?: 0L
        val endDate = startDate + Duration.ofDays(windowDays).toMillis()
        return clock.currentTimeMillis() > endDate
    }

    private fun startOfDayInZone(millis: Long, timeZone: DateTimeZone): DateTime {
        return millis.toDateTime().withZone(timeZone).withTimeAtStartOfDay()
    }

    private fun brandOrderTokenOf(trackedOrder: TrackedOrder): String? = when (trackedOrder) {
        is TrackedOrder.BrandOrder -> trackedOrder.brandOrderToken
        is TrackedOrder.FulfillmentOrder -> null
    }

    private fun fulfillmentOrderTokenOf(trackedOrder: TrackedOrder): String? = when (trackedOrder) {
        is TrackedOrder.BrandOrder -> null
        is TrackedOrder.FulfillmentOrder -> trackedOrder.fulfillmentOrderToken
    }

    private sealed interface TrackedOrder {
        data class BrandOrder(
            val brandOrderToken: String,
        ) : TrackedOrder

        data class FulfillmentOrder(
            val fulfillmentOrderToken: String,
            val reviewableBrandOrderTokens: List<String>,
        ) : TrackedOrder
    }

    /** The fields a dashboard card renders, read from each shipment update proto so one mapping path renders all. */
    private data class ShipmentCard(
        val trackedOrder: TrackedOrder?,
        val orderToken: String?,
        val brandToken: String?,
        val brandName: String?,
        val brandImage: Image?,
        val productOptionImages: List<Image>,
        val totalProducts: Int?,
        val stateInfo: BrandOrderStateInfoV3?,
        val expectedDeliveryWindow: DeliveryWindow?,
        val additionalBrandCount: Int?,
        val isInMultiBrandFaireSourceOrder: Boolean,
    )

    private data class TitleAndColor(
        val title: String,
        val titleColor: ServerColor? = null,
    )
}
