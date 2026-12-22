package com.faire.layout.homepage

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.events.ComponentContainerData
import com.faire.layout.CoreLayoutSetting.CONDENSED_RECENTLY_VIEWED_TILE_WEB_XP_260604
import com.faire.layout.CoreLayoutSetting.RESPONSIVE_MOBILE_TILE_WIDTH_260306
import com.faire.layout.OnClickEventNames.RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN
import com.faire.layout.ProductForEnrichment
import com.faire.layout.homepage.LayoutRecommenderUtils.Companion.MAX_TOKENS_TO_STORE_IN_DYNAMO_FOR_SEE_MORE
import com.faire.layout.product_tiles.policy.applyDiscoverOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.IdentifierBasedComponentRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.SeeMoreRecommenderType
import com.faire.proto.data.Tile.ProductTileVariant.CONDENSED
import com.faire.proto.data.Tile.ProductTileVariant.DISCOVERY_TILE
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.recommendations.GenericRecommender
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.recommendations.recommenders.product.filter_applier.RetailerPreSignupProductFetcher
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CAROUSEL_TITLE_KEY = "layout.recently_viewed.title"
private const val MULTI_USER_TITLE_KEY = "layout.recently_viewed.multi_users_retailer_title"

private const val MIN_VISITED_PRODUCTS = 3

private const val LEGACY_SOURCE_NAME = "RecentlyViewedProductsSduiRecommender"

/**
 * Emits the homepage recently-viewed products carousel as an SDUI [Component] directly.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
class RecentlyViewedProductsSduiRecommenderV2 @Inject internal constructor(
    private val layoutRecommenderUtils: LayoutRecommenderUtils,
    private val seeMoreLayoutRecommenderUtils: SeeMoreLayoutRecommenderUtils,
    private val recentlyViewedRecommendationService: RecentlyViewedRecommendationService,
    private val genericProductTokenRecommenderFactory: GenericRecommender.Factory<Token<PRODUCT>>,
    private val retailerPreSignUpProductFetcherFactory: RetailerPreSignupProductFetcher.Factory,
    private val productCarouselBuilder: RecommenderProductCarouselBuilder,
    private val sduiNavigationLinkResolver: SDUINavigationLinkResolver,
    private val renderableTileAdaptorResolver: RenderableProductTileAdaptorResolver,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) : IdentifierBasedComponentRecommender<RecentlyViewedProductsSduiDataV2, RecentlyViewedProductsSduiDataV2> {

    override val config = RecommenderConfig(
        minTileOverride = MIN_VISITED_PRODUCTS,
        shuffleTokens = false,
        productTilePolicy = productTilePolicy { applyDiscoverOverlay() },
    )

    override fun generate(
        context: LayoutCalculatorContext,
        identifier: String,
    ): List<RecentlyViewedProductsSduiDataV2>? {
        if (context.retailerToken == null) return null

        // Real-time clicks only capture post-signup activity, so fetch pre-signup browse activity here
        // (mirroring the legacy recommender) and carry it forward for update() to merge with the
        // real-time clicked tokens.
        val recommenderRetailer = RecommenderRetailer.fromLayoutRetailer(context.retailer)
        val preSignUpTokens = genericProductTokenRecommenderFactory
            .create(retailer = recommenderRetailer, sourceName = LEGACY_SOURCE_NAME)
            .getFromDataSources(
                listOfNotNull(
                    context.retailerPreSignUpActivity?.let { retailerPreSignUpActivity ->
                        retailerPreSignUpProductFetcherFactory.create(
                            audience = Unit,
                            data = RetailerPreSignupProductFetcher.RetailerPreSignupProductFetcherData(
                                retailerPreSignUpActivity = retailerPreSignUpActivity,
                            ),
                        )
                    },
                ),
            )
            .takeResults(MAX_TOKENS_TO_STORE_IN_DYNAMO_FOR_SEE_MORE, MIN_VISITED_PRODUCTS)
            ?: listOf()

        return listOf(
            RecentlyViewedProductsSduiDataV2(
                onClickEventName = RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN,
                recoveryKeys = preSignUpTokens.map { ProductForEnrichment(token = it) },
            ),
        )
    }

    override fun update(
        context: LayoutCompilerContext,
        data: RecentlyViewedProductsSduiDataV2,
    ): RecentlyViewedProductsSduiDataV2? {
        val maxTokens = seeMoreLayoutRecommenderUtils.getMaxTokensForLayout(context.displayPage)
        val carousel = recentlyViewedRecommendationService.resolveCarousel(
            retailerToken = context.retailerToken,
            offlineRetrievedProductTokens = data.recoveryKeys.map { it.token.id },
            maxTokens = maxTokens,
            retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData),
        ) ?: return null

        return RecentlyViewedProductsSduiDataV2(
            onClickEventName = RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN,
            recoveryKeys = carousel.tokens.map { ProductForEnrichment(token = it.toToken()) },
            type = ComponentType.PRODUCT_TILE_CAROUSEL,
            settingsToAssignOnClientView = data.settingsToAssignOnClientView + carousel.assignSettingOnClientView,
        )
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: RecentlyViewedProductsSduiDataV2,
        batch: TileBatch,
    ): List<Component> {
        val title = resolveTitle(context)
        val isMobileApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp == true
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData)
        val useCondensedProductTile = isMobileApp || (
            retailerSessionData != null &&
                settings.get(retailerSessionData, CONDENSED_RECENTLY_VIEWED_TILE_WEB_XP_260604)
            )
        val tileVariant = if (useCondensedProductTile) CONDENSED else DISCOVERY_TILE
        val cta = buildSeeMoreCta(
            title = title,
            tokenCount = data.recoveryKeys.size,
            isMobileApp = isMobileApp,
        )
        val renderableTileAdaptor = renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
            sessionData = context.sessionData,
            setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929,
        )
        return productCarouselBuilder.buildProductCarousel(
            context = context,
            data = data,
            batch = batch,
            title = title,
            componentName = RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN,
            componentContainerData = ComponentContainerData.forProduct(
                productSurfaceContainer = ProductSurfaceContainer.HOME_RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN,
                productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
            ),
            variant = tileVariant,
            carouselStyle = HomepageProductCarouselStyle.CAROUSEL_STYLE,
            componentContainerStyle = HomepageProductCarouselStyle.containerStyle(isMobileApp),
            ctaButton = cta?.button(isMobileApp),
            onView = buildOnViewActions(context, data),
            slateActionFallbackLabel = cta?.label,
            tileRendering = ProductTileRenderingSpec(
                renderableTileAdaptor = renderableTileAdaptor,
            ),
        )
    }

    private fun resolveTitle(context: LayoutCompilerContext): String {
        return if (context.isMultiUserRetailer) {
            stringTranslator.get(MULTI_USER_TITLE_KEY)
        } else {
            stringTranslator.get(CAROUSEL_TITLE_KEY)
        }
    }

    private fun buildSeeMoreCta(
        title: String,
        tokenCount: Int,
        isMobileApp: Boolean,
    ): HomepageProductCarouselStyle.Cta? {
        val cta = layoutRecommenderUtils.getSeeMoreCta(
            seeMoreRecommenderType = SeeMoreRecommenderType.RECENTLY_VIEWED,
            tokenCount = tokenCount,
            title = title,
        )
        val ctaLink = cta.ctaLink ?: return null
        val ctaText = cta.ctaText ?: return null
        if (!isMobileApp && ctaText.isBlank()) {
            return null
        }
        return HomepageProductCarouselStyle.Cta(label = ctaText, link = resolveCtaLink(ctaLink))
    }

    private fun resolveCtaLink(ctaLink: String): String {
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val httpUrl = if (ctaLink.startsWith("/")) {
            urlFactory.ctaLinkedPage(ctaLink)
        } else {
            urlFactory.tryParseAbsoluteUrl(ctaLink)
        } ?: return ctaLink
        return sduiNavigationLinkResolver.resolveLink(httpUrl)
    }

    private fun buildOnViewActions(
        context: LayoutCompilerContext,
        data: RecentlyViewedProductsSduiDataV2,
    ): List<Action> {
        val isMobileApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp == true
        return buildList {
            data.settingsToAssignOnClientView.forEach { settingName ->
                add(Action(assignSetting = AssignSettingAction(settingName = settingName)))
            }
            if (context.displayPage == LayoutElement.DisplayPage.HOMEPAGE ||
                context.displayPage == LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2
            ) {
                add(Action(assignSetting = AssignSettingAction(settingName = RESPONSIVE_MOBILE_TILE_WIDTH_260306.name)))
                if (!isMobileApp) {
                    add(
                        Action(
                            assignSetting = AssignSettingAction(
                                settingName = CONDENSED_RECENTLY_VIEWED_TILE_WEB_XP_260604.name,
                            ),
                        ),
                    )
                }
            }
        }
    }
}
