package com.faire.layout.home_feed

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.LayoutServiceSetting.STORES_LIKE_YOURS_XP_261126
import com.faire.layout.OnClickEventNames
import com.faire.layout.ProductForEnrichment
import com.faire.layout.home_feed.SDUIStoresLikeYoursBannerComponentFactory.VariantSpec
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.RecommenderAssignmentComponentFactory
import com.faire.layout.recommendations.sdui.RecommenderProductTileResolver
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.stores_like_yours.StoresLikeYoursHubProductCarouselBuilder
import com.faire.layout.stores_like_yours.StoresLikeYoursModuleData
import com.faire.layout.stores_like_yours.StoresLikeYoursSignals
import com.faire.layout.stores_like_yours.StoresLikeYoursStoreTypeLabelResolver
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.TileBatch
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.Tile
import com.faire.proto.layout.StoresLikeYoursArm
import com.faire.retailers.RetailerGoogleStoreTypeCache
import com.faire.retailers.gst_image.GstImageUrls
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CHIPS_TITLE_KEY = "layout.api.stores_like_yours_signal_chips_carousel.title"
private const val CHIPS_LABEL_KEY = "layout.api.stores_like_yours_banner.chips_label"
private const val MATCHED_COPY_TITLE_KEY = "layout.api.stores_like_yours_matched_copy_carousel.title"
private const val MATCHED_COPY_TITLE_FALLBACK_KEY = "layout.api.stores_like_yours_banner.matched_copy_title_fallback"
private const val MATCHED_COPY_EYEBROW_KEY = "layout.api.stores_like_yours_banner.matched_copy_eyebrow"
private const val MATCHED_COPY_BODY_KEY = "layout.api.stores_like_yours_matched_copy_carousel.subtitle"
private const val CTA_LABEL_KEY = "layout.api.stores_like_yours_banner.cta_label"

private const val CONTROL_COMPONENT_NAME = "stores_like_yours_control_assignment"
private const val HUB_PATH = "/stores-like-yours"
private const val BANNER_TILE_COUNT = 6
private const val MAX_CHIPS = 4

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class HomeFeedStoresLikeYoursProducerRecommender @Inject constructor(
    private val storesLikeYoursModuleData: StoresLikeYoursModuleData,
    private val tileResolver: RecommenderProductTileResolver,
    private val stringTranslator: StringTranslator,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val navigationLinkResolver: SDUINavigationLinkResolver,
    private val googleStoreTypeCache: RetailerGoogleStoreTypeCache,
    private val storeTypeLabelResolver: StoresLikeYoursStoreTypeLabelResolver,
) : ComponentProducerRecommender<HomeFeedStoresLikeYoursData>() {

    override val config = RecommenderConfig(
        minTileOverride = StoresLikeYoursHubProductCarouselBuilder.MIN_PRODUCTS,
        maxTileOverride = BANNER_TILE_COUNT,
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            if (context.platform == LayoutElement.Platform.APP) return@produced null
            val requestContext = context.resolveHomeFeedRequestContext() ?: return@produced null
            if (requestContext.pageNumber > 1) return@produced null
            val banner = storesLikeYoursModuleData.banner(requestContext.retailerSessionData, context.retailer)
                ?: return@produced null

            HomeFeedStoresLikeYoursData(
                arm = banner.arm,
                signals = banner.signals,
                storeType = storeType(banner.arm, requestContext.retailerSessionData.retailerToken, context.localeKey),
                recoveryKeys = banner.products.map { ProductForEnrichment(token = it) },
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: HomeFeedStoresLikeYoursData,
        batch: TileBatch,
    ): List<Component> {
        if (data.arm == StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_CONTROL) return controlSpacer(context, data, batch)
        val title = title(data) ?: return listOf()
        val variant = variant(data) ?: return listOf()
        val tiles = resolveTiles(context, data, batch)
        return listOfNotNull(
            SDUIStoresLikeYoursBannerComponentFactory.buildComponent(
                title = title,
                ctaLabel = stringTranslator.get(CTA_LABEL_KEY),
                ctaOnClick = listOf(Action(navigate = NavigateAction(link = hubLink()))),
                tiles = tiles,
                variant = variant,
                requestId = context.requestId,
                componentContainerData = ComponentContainerDefinitionConverter
                    .getProductComponentContainerData(data.onClickEventName),
                onView = assignExperimentOnView(),
            ),
        )
    }

    /**
     * Control goes through the same filtering and tile resolution as the treatments and shows nothing, but records the
     * experiment assignment when a treatment would have rendered its banner, so that every arm is counted on the same
     * retailers.
     */
    private fun controlSpacer(
        context: LayoutCompilerContext,
        data: HomeFeedStoresLikeYoursData,
        batch: TileBatch,
    ): List<Component> {
        if (resolveTiles(context, data, batch).isEmpty()) return listOf()
        return listOf(
            RecommenderAssignmentComponentFactory.buildAssignmentSpacer(
                context = context,
                componentName = CONTROL_COMPONENT_NAME,
                settingToAssign = STORES_LIKE_YOURS_XP_261126.name,
            ),
        )
    }

    private fun resolveTiles(
        context: LayoutCompilerContext,
        data: HomeFeedStoresLikeYoursData,
        batch: TileBatch,
    ): List<Tile> {
        return tileResolver.resolveProductTiles(
            context = context,
            data = data,
            batch = batch,
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                    sessionData = context.sessionData,
                    setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929,
                ),
            ),
        )
    }

    private fun assignExperimentOnView(): List<Action> {
        return listOf(Action(assignSetting = AssignSettingAction(settingName = STORES_LIKE_YOURS_XP_261126.name)))
    }

    private fun storeType(
        arm: StoresLikeYoursArm,
        retailerToken: Token<RETAILER>,
        localeKey: LocaleKey,
    ): String? {
        if (arm != StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_MATCHED_COPY) return null
        val googleStoreType = googleStoreTypeCache.getGoogleStoreType(retailerToken)
            ?.let(GstImageUrls::normalizeGoogleStoreType)
            ?: return null
        return storeTypeLabelResolver.resolve(googleStoreType, localeKey)
    }

    private fun title(data: HomeFeedStoresLikeYoursData): String? {
        return when (data.arm) {
            StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS -> stringTranslator.get(CHIPS_TITLE_KEY)

            StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_MATCHED_COPY -> matchedCopyTitle(data.storeType)

            StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_UNKNOWN,
            StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_CONTROL,
            -> null
        }
    }

    private fun matchedCopyTitle(storeType: String?): String {
        if (storeType == null) return stringTranslator.get(MATCHED_COPY_TITLE_FALLBACK_KEY)
        return stringTranslator.get(MATCHED_COPY_TITLE_KEY, mapOf("storeType" to storeType))
    }

    private fun variant(data: HomeFeedStoresLikeYoursData): VariantSpec? {
        return when (data.arm) {
            StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS ->
                VariantSpec.SignalChips(
                    label = stringTranslator.get(CHIPS_LABEL_KEY),
                    chips = data.signals?.chips.orEmpty().take(MAX_CHIPS),
                )

            StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_MATCHED_COPY ->
                VariantSpec.MatchedCopy(
                    eyebrow = stringTranslator.get(MATCHED_COPY_EYEBROW_KEY),
                    body = stringTranslator.get(MATCHED_COPY_BODY_KEY),
                )

            StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_UNKNOWN,
            StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_CONTROL,
            -> null
        }
    }

    private fun hubLink(): String {
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        return navigationLinkResolver.resolveLink(urlFactory.ctaLinkedPage(HUB_PATH))
    }
}

internal data class HomeFeedStoresLikeYoursData(
    override val recommenderClassName: String? = null,
    override val recoveryKeys: List<ProductForEnrichment>,
    val arm: StoresLikeYoursArm,
    val signals: StoresLikeYoursSignals?,
    val storeType: String?,
) : RecommenderDataWithProductTiles {
    override val identifier: String? = null
    override val onClickEventName: String = OnClickEventNames.STORES_LIKE_YOURS_BANNER_PRODUCTS
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL
    override val showVerticalImagery: Boolean? = null
}
