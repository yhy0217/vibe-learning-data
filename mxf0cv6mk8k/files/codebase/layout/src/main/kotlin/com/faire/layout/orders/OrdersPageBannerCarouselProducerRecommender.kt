package com.faire.layout.orders

import com.faire.conductor.InternalConductorClient
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.internal_service.GetConductorComponentsBySurfaceRequest
import com.faire.internal_service.GetRecentBrandOrderShipmentUpdatesRequest
import com.faire.internal_service.GetRecentShipmentUpdatesRequest
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.OnClickEventNames
import com.faire.layout.server_driven_ui_converters.utils.SDUIOrdersPageBannerCarouselFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.orders.InternalRecentShipmentUpdatesClient
import com.faire.producers.api.Produces
import com.faire.proto.conductor.FeatureName
import com.faire.proto.data.Action
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.ConductorComponentType
import com.faire.proto.data.ConductorSurface
import com.faire.proto.data.MessagingBannerComponent
import com.faire.proto.data.OrdersPageBannerCarouselComponent.OrdersPageBanner
import com.faire.proto.data.OrdersPageBannerCarouselComponent.OrdersPageBannerCarouselItem
import com.faire.proto.data.RecentBrandOrderShipmentUpdatesResponse.BrandOrderShipmentUpdate
import com.faire.proto.data.RecentShipmentUpdatesResponse.RecentShipmentUpdate
import com.faire.proto.settings.ThreeVariantXP
import com.faire.settings.CoreOrdersAndReviewsSetting.ORDER_TRACKING_DASHBOARD_FULFILLMENT_ORDER_CARDS_261029
import com.faire.settings.CoreOrdersAndReviewsSetting.ORDER_TRACKING_DASHBOARD_XP_260827
import com.faire.settings.FulfilledByFaireSetting.FAIRE_SOURCE_BATCHED_ORDER_VIEW_ENABLED_270526
import com.faire.settings.MobileBrandRefinementSetting.MOBILE_BRAND_REFINEMENT_ORDERS_XP1_261125
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_CONDUCTOR_BANNERS = 1
private const val EXCLUSIVE_MESSAGING_BANNER_COMPONENT_ID =
    "orders_page_opening_soon_idv_orders_on_hold_banner_carousel"
private const val CONDUCTOR_BANNER_FETCH_FAILURE_LOG_KEY =
    "orders-page-banner-carousel-conductor-fetch-failure"
private const val SHIPMENT_UPDATES_FETCH_FAILURE_LOG_KEY =
    "orders-page-banner-carousel-shipment-updates-fetch-failure"
private const val SHIPMENT_UPDATES_V2_FETCH_FAILURE_LOG_KEY =
    "orders-page-banner-carousel-shipment-updates-v2-fetch-failure"

private val logger = Logger.getLogger(ProductArea.RETAILER_ORDER_MANAGEMENT)
private val slowLogger = SlowLogger(logger)

@Singleton
@TagProductArea(ProductArea.RETAILER_ORDER_MANAGEMENT)
class OrdersPageBannerCarouselProducerRecommender @Inject internal constructor(
    private val internalConductorClient: InternalConductorClient,
    private val recentShipmentUpdatesClient: InternalRecentShipmentUpdatesClient,
    private val shipmentItemMapper: OrdersPageCarouselShipmentItemMapper,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
) : ComponentProducerRecommender<OrdersPageBannerCarouselUpdatedData>() {

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return@produced null
            val retailerToken = context.retailerTokenOptional ?: return@produced null
            val userToken = retailerSessionData.userToken ?: return@produced null

            val fetchedBanner = fetchOptionalBanner(
                retailerTokenId = retailerToken.id,
                userTokenId = userToken.id,
            )
            if (fetchedBanner is FetchedOrdersPageBanner.ExclusiveMessaging) {
                return@produced OrdersPageBannerCarouselUpdatedData(
                    onClickEventName = OnClickEventNames.ORDERS_PAGE_BANNER_CAROUSEL,
                    items = listOf(),
                    exclusiveMessagingBanner = fetchedBanner.messagingBanner,
                    exclusiveMessagingBannerOnViewActions = fetchedBanner.onViewActions,
                )
            }

            val shipmentItems = fetchShipmentItems(retailerSessionData, retailerTokenId = retailerToken.id)
            val hasEligibleOrderCard = shipmentItems.any { mappedItem ->
                mappedItem.item.orderTracking != null || mappedItem.item.orderReview != null
            }

            when (resolveDashboardBucket(retailerSessionData, hasEligibleOrderCard)) {
                ThreeVariantXP.Bucket.VARIANT_2 -> buildDashboardData(
                    fetchedBanner = fetchedBanner,
                    shipmentItems = shipmentItems,
                    hasEligibleOrderCard = hasEligibleOrderCard,
                    upsellAtStart = true,
                )
                ThreeVariantXP.Bucket.VARIANT_3 -> buildDashboardData(
                    fetchedBanner = fetchedBanner,
                    shipmentItems = shipmentItems,
                    hasEligibleOrderCard = hasEligibleOrderCard,
                    upsellAtStart = false,
                )
                ThreeVariantXP.Bucket.CONTROL,
                ThreeVariantXP.Bucket.BUCKET_UNKNOWN,
                -> buildBrandRefinedBannerOnlyData(retailerSessionData, fetchedBanner)
            }
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: OrdersPageBannerCarouselUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val exclusiveMessagingBanner = data.exclusiveMessagingBanner
        if (exclusiveMessagingBanner != null) {
            val componentId = EXCLUSIVE_MESSAGING_BANNER_COMPONENT_ID
            return listOf(
                Component(
                    id = componentId,
                    messagingBannerComponent = exclusiveMessagingBanner,
                    onView = data.exclusiveMessagingBannerOnViewActions,
                    isRequiredForInteractivity = true,
                    loggingData = ComponentLoggingData(
                        componentType = ConductorComponentType.MESSAGING_BANNER.name,
                        componentName = componentId,
                        componentInstanceIdentifier = componentId,
                        componentContainerDefinition = ComponentContainerDefinitionConverter
                            .getComponentContainerDefinition(componentId),
                    ),
                ),
            )
        }
        if (data.items.isEmpty()) return listOf()

        return listOf(
            SDUIOrdersPageBannerCarouselFactory.buildComponent(
                items = data.items,
                componentName = OnClickEventNames.ORDERS_PAGE_BANNER_CAROUSEL,
            ),
        )
    }

    private fun fetchShipmentItems(
        retailerSessionData: RetailerSessionData,
        retailerTokenId: String,
    ): List<OrdersPageCarouselMappedItem> {
        val groupByFulfillmentOrder =
            settings.get(retailerSessionData, FAIRE_SOURCE_BATCHED_ORDER_VIEW_ENABLED_270526) &&
                settings.get(retailerSessionData, ORDER_TRACKING_DASHBOARD_FULFILLMENT_ORDER_CARDS_261029)
        return if (groupByFulfillmentOrder) {
            shipmentItemMapper.mapV2(fetchOptionalShipmentUpdatesV2(retailerTokenId = retailerTokenId))
        } else {
            shipmentItemMapper.map(fetchOptionalShipmentUpdates(retailerTokenId = retailerTokenId))
        }
    }

    private fun resolveDashboardBucket(
        retailerSessionData: RetailerSessionData,
        hasEligibleOrderCard: Boolean,
    ): ThreeVariantXP.Bucket {
        return if (hasEligibleOrderCard) {
            settings.getAndRecordAssignment(retailerSessionData, ORDER_TRACKING_DASHBOARD_XP_260827)
        } else {
            settings.get(retailerSessionData, ORDER_TRACKING_DASHBOARD_XP_260827)
        }
    }

    private fun buildDashboardData(
        fetchedBanner: FetchedOrdersPageBanner?,
        shipmentItems: List<OrdersPageCarouselMappedItem>,
        hasEligibleOrderCard: Boolean,
        upsellAtStart: Boolean,
    ): OrdersPageBannerCarouselUpdatedData? {
        val bannerItem = (fetchedBanner as? FetchedOrdersPageBanner.CarouselItem)?.let { fetched ->
            OrdersPageBannerCarouselItem(
                banner = buildOrdersPageBanner(
                    banner = fetched.banner,
                    featureName = fetched.featureName,
                    hasOrderTrackingCard = hasEligibleOrderCard,
                ),
            )
        }
        if (bannerItem == null && shipmentItems.isEmpty()) {
            return null
        }

        return OrdersPageBannerCarouselUpdatedData(
            onClickEventName = OnClickEventNames.ORDERS_PAGE_BANNER_CAROUSEL,
            items = OrdersPageCarouselAnalytics.attachItemAnalytics(
                bannerItem = bannerItem,
                mappedItems = shipmentItems,
                upsellAtStart = upsellAtStart,
            ),
        )
    }

    private fun buildBrandRefinedBannerOnlyData(
        retailerSessionData: RetailerSessionData,
        fetchedBanner: FetchedOrdersPageBanner?,
    ): OrdersPageBannerCarouselUpdatedData? {
        if (fetchedBanner !is FetchedOrdersPageBanner.CarouselItem) return null
        if (actionScopedRequestInformation.getIfInScope()?.isMobileApp != true) return null
        if (!settings.get(retailerSessionData, MOBILE_BRAND_REFINEMENT_ORDERS_XP1_261125)) return null

        return buildDashboardData(
            fetchedBanner = fetchedBanner,
            shipmentItems = listOf(),
            hasEligibleOrderCard = false,
            upsellAtStart = true,
        )
    }

    private fun buildOrdersPageBanner(
        banner: OrdersPageBanner,
        featureName: FeatureName?,
        hasOrderTrackingCard: Boolean,
    ): OrdersPageBanner {
        val isMobile = OrdersPageOrderTrackingClickActionResolver.isMobileAppOrMobileWeb(actionScopedRequestInformation.getIfInScope())
        val applyPosBannerOnlyTitle = !isMobile &&
            !hasOrderTrackingCard &&
            featureName == FeatureName.POS_INTEGRATION
        val suppressImages = isMobile &&
            (hasOrderTrackingCard || featureName == FeatureName.APP_DOWNLOAD)
        if (!applyPosBannerOnlyTitle && !suppressImages) {
            return banner
        }

        val inlineImage = banner.inlineImage
        if (inlineImage != null) {
            val titleOverride = if (applyPosBannerOnlyTitle) {
                OrdersPagePosBannerCarouselCopy.bannerOnlyTitleForCompactTitle(
                    compactTitle = inlineImage.title,
                    stringTranslator = stringTranslator,
                )
            } else {
                null
            }
            return banner.copy(
                inlineImage = inlineImage.copy(
                    title = titleOverride ?: inlineImage.title,
                    images = if (suppressImages) listOf() else inlineImage.images,
                ),
            )
        }

        val fullHeightImage = banner.fullHeightImage
        if (fullHeightImage != null) {
            val titleOverride = if (applyPosBannerOnlyTitle) {
                OrdersPagePosBannerCarouselCopy.bannerOnlyTitleForCompactTitle(
                    compactTitle = fullHeightImage.title,
                    stringTranslator = stringTranslator,
                )
            } else {
                null
            }
            return banner.copy(
                fullHeightImage = fullHeightImage.copy(
                    title = titleOverride ?: fullHeightImage.title,
                    image = if (suppressImages) null else fullHeightImage.image,
                ),
            )
        }

        return banner
    }

    private fun fetchOptionalBanner(
        retailerTokenId: String,
        userTokenId: String,
    ): FetchedOrdersPageBanner? {
        return try {
            val response = internalConductorClient.getComponentsBySurface(
                GetConductorComponentsBySurfaceRequest(
                    retailerToken = retailerTokenId,
                    userToken = userTokenId,
                    surface = ConductorSurface.RETAILER_ORDERS_PAGE_BANNER_CAROUSEL,
                    limit = MAX_CONDUCTOR_BANNERS,
                ),
            )
            val component = response.components.firstOrNull() ?: return null
            val messagingBanner = component.messagingBanner
            if (messagingBanner != null) {
                return FetchedOrdersPageBanner.ExclusiveMessaging(
                    messagingBanner = messagingBanner,
                    onViewActions = component.onViewActions,
                )
            }
            val banner = component.ordersPageBanner ?: return null
            FetchedOrdersPageBanner.CarouselItem(
                banner = banner,
                featureName = component.featureName,
            )
        } catch (e: Exception) {
            slowLogger.warn(
                key = CONDUCTOR_BANNER_FETCH_FAILURE_LOG_KEY,
                throwable = e,
                messageSupplier = {
                    "Failed to fetch optional orders page Conductor banner; failing open without banner"
                },
                metadataSupplier = {
                    CustomLogDetails.metadata(
                        "surface" to ConductorSurface.RETAILER_ORDERS_PAGE_BANNER_CAROUSEL.name,
                    )
                },
            )
            null
        }
    }

    private fun fetchOptionalShipmentUpdates(
        retailerTokenId: String,
    ): List<BrandOrderShipmentUpdate> {
        return try {
            recentShipmentUpdatesClient.getRecentShipmentUpdates(
                GetRecentBrandOrderShipmentUpdatesRequest(retailerToken = retailerTokenId),
            ).shipmentUpdates
        } catch (e: Exception) {
            slowLogger.warn(
                key = SHIPMENT_UPDATES_FETCH_FAILURE_LOG_KEY,
                throwable = e,
                messageSupplier = {
                    "Failed to fetch optional orders page shipment updates; failing open without shipment items"
                },
                metadataSupplier = {
                    CustomLogDetails.metadata(
                        "retailerToken" to retailerTokenId,
                    )
                },
            )
            listOf()
        }
    }

    private fun fetchOptionalShipmentUpdatesV2(
        retailerTokenId: String,
    ): List<RecentShipmentUpdate> {
        return try {
            recentShipmentUpdatesClient.getRecentShipmentUpdatesV2(
                GetRecentShipmentUpdatesRequest(retailerToken = retailerTokenId),
            ).shipmentUpdates
        } catch (e: Exception) {
            slowLogger.warn(
                key = SHIPMENT_UPDATES_V2_FETCH_FAILURE_LOG_KEY,
                throwable = e,
                messageSupplier = {
                    "Failed to fetch optional orders page v2 shipment updates; failing open without shipment items"
                },
                metadataSupplier = {
                    CustomLogDetails.metadata(
                        "retailerToken" to retailerTokenId,
                    )
                },
            )
            listOf()
        }
    }
}

private sealed class FetchedOrdersPageBanner {
    data class ExclusiveMessaging(
        val messagingBanner: MessagingBannerComponent,
        val onViewActions: List<Action>,
    ) : FetchedOrdersPageBanner()
    data class CarouselItem(
        val banner: OrdersPageBanner,
        val featureName: FeatureName?,
    ) : FetchedOrdersPageBanner()
}

data class OrdersPageBannerCarouselUpdatedData(
    override val recommenderClassName: String? = null,
    override val identifier: String? = null,
    override val onClickEventName: String? = null,
    override val type: ComponentType? = null,
    val items: List<OrdersPageBannerCarouselItem>,
    val exclusiveMessagingBanner: MessagingBannerComponent? = null,
    val exclusiveMessagingBannerOnViewActions: List<Action> = listOf(),
) : RecommenderData
