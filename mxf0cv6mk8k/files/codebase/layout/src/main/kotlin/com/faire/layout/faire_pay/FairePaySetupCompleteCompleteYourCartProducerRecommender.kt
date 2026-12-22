package com.faire.layout.faire_pay

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.BrandHighlightGridComponentBuilder
import com.faire.homepage.BrandHighlightTileData
import com.faire.homepage.HomeFeedCompleteYourCartProductsService
import com.faire.layout.BrandForEnrichment
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.OnClickEventNames.FAIRE_PAY_SETUP_COMPLETE_COMPLETE_YOUR_CART_PRODUCTS_CAROUSEL
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.home_feed.Xp3StructuredFeedEligibilityResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.SlateCarouselCandidate
import com.faire.layout.server_driven_ui_converters.utils.SlateCarouselEligibilityResolver
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithBrandTiles
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.proto.data.CarouselStyle
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextStyleType
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY
import com.faire.proto.logging.ProductSurfaceContainer.FAIRE_PAY_SETUP_COMPLETE_COMPLETE_YOUR_CART_CAROUSEL
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val PRODUCTS_PER_BRAND_HIGHLIGHT_TILE = 4
private const val MIN_ELIGIBLE_BRANDS = 4
private const val MOBILE_AND_ABOVE_NUM_TILES_FLOAT = 1.2f
private const val TABLET_AND_ABOVE_NUM_TILES_FLOAT = 3f
private const val DESKTOP_AND_ABOVE_NUM_TILES_FLOAT = 4f

private val COMPLETE_YOUR_CART_PRODUCT_CONTAINER_DEFINITION = ProductContainerDefinition(
    productSurfaceContainer = FAIRE_PAY_SETUP_COMPLETE_COMPLETE_YOUR_CART_CAROUSEL,
    productContainerVariant = PRODUCT_CONTAINER_VARIANT_EMPTY,
)

private val COMPLETE_YOUR_CART_CAROUSEL_STYLE = SDUICarouselComponentFactory.StyleSpec(
    tileSpacing = SDUICarouselComponentFactory.TileSpacingSpec.Simple(Spacing.R),
    navigationControl = CarouselStyle.NavigationControl.DEFAULT_PRIMARY_NAVIGATION_CONTROL,
    loopBehavior = CarouselStyle.LoopBehavior.NO_LOOP,
    tileWidth = CarouselStyle.TileWidth(
        fractional = CarouselStyle.FractionalTileWidth(
            responsiveTilesPerSlide = ResponsiveFloat(
                mobileAndAbove = MOBILE_AND_ABOVE_NUM_TILES_FLOAT,
                tabletAndAbove = TABLET_AND_ABOVE_NUM_TILES_FLOAT,
                desktopAndAbove = DESKTOP_AND_ABOVE_NUM_TILES_FLOAT,
            ),
        ),
    ),
)

@Singleton
@TagProductArea(ProductArea.FAIRE_PAY)
internal class FairePaySetupCompleteCompleteYourCartProducerRecommender @Inject constructor(
    private val completeYourCartProductsService: HomeFeedCompleteYourCartProductsService,
    private val brandHighlightGridComponentBuilder: BrandHighlightGridComponentBuilder,
    private val stringTranslator: StringTranslator,
    private val slateEligibilityResolver: SlateCarouselEligibilityResolver,
    private val sduiTextSiblingDualWriter: SDUITextSiblingDualWriter,
) : ComponentProducerRecommender<FairePaySetupCompleteCompleteYourCartData>() {

    override val config = RecommenderConfig(
        minTileOverride = MIN_ELIGIBLE_BRANDS,
        filterContent = false,
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val requestContext = context.resolveFairePaySetupCompleteRequestContext() ?: return@produced null

            val targetBrandCartedProducts = completeYourCartProductsService
                .getTargetBrandCartedProductsForRetailer(requestContext.retailerToken)
            if (targetBrandCartedProducts.isEmpty()) return@produced null

            val moreFromBrandProducts = completeYourCartProductsService.getMoreFromBrandProductsForRetailer(
                retailerToken = requestContext.retailerToken,
                requestId = requestContext.requestId,
                targetBrandCartedProducts = targetBrandCartedProducts,
                productContainerDefinition = COMPLETE_YOUR_CART_PRODUCT_CONTAINER_DEFINITION,
            )
            if (!Xp3StructuredFeedEligibilityResolver.isEligibleForCompleteYourCart(moreFromBrandProducts)) return@produced null

            val tileDataByBrand = moreFromBrandProducts.entries.mapNotNull { (brandToken, rpcProducts) ->
                brandHighlightGridComponentBuilder.resolveTileData(
                    brandToken = brandToken,
                    rpcProducts = rpcProducts,
                    displayPage = ComponentDisplayPage.FAIRE_PAY_SETUP_COMPLETE_PAGE,
                    numProductsPerTile = PRODUCTS_PER_BRAND_HIGHLIGHT_TILE,
                )?.let { brandToken to it }
            }.toMap()

            if (tileDataByBrand.isEmpty()) return@produced null
            FairePaySetupCompleteCompleteYourCartData(
                recoveryKeys = tileDataByBrand.keys.map { BrandForEnrichment(token = it) },
                tileDataByBrand = tileDataByBrand,
                requestId = requestContext.requestId,
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: FairePaySetupCompleteCompleteYourCartData,
        batch: TileBatch,
    ): List<Component> {
        val retailerSessionData = context.resolveFairePaySetupCompleteRequestContext()?.retailerSessionData
            ?: return listOf()
        val brandTilesByToken = data.recoverBrandTiles(batch)

        val tiles = data.recoveryKeys.mapNotNull { (brandToken) ->
            val brandTile = brandTilesByToken[brandToken]?.brandTile ?: return@mapNotNull null
            val tileData = data.tileDataByBrand[brandToken] ?: return@mapNotNull null
            brandHighlightGridComponentBuilder.buildCompleteYourCartTile(
                brandToken = brandToken,
                brandTile = brandTile,
                tileData = tileData,
                requestId = data.requestId,
            )
        }
        if (tiles.size < MIN_ELIGIBLE_BRANDS) return listOf()

        val title = stringTranslator.get("layout.faire_pay_setup_complete.complete_your_cart.title")
        val loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
            componentName = FAIRE_PAY_SETUP_COMPLETE_COMPLETE_YOUR_CART_PRODUCTS_CAROUSEL,
            componentInstanceIdentifier = null,
            requiredForPageLoadAnalytics = null,
            requestId = context.requestId,
            componentContainerData = ComponentContainerDefinitionConverter
                .toComponentContainerData(FAIRE_PAY_SETUP_COMPLETE_COMPLETE_YOUR_CART_PRODUCTS_CAROUSEL),
        )
        val slateConfiguration = slateEligibilityResolver.resolve(
            candidate = SlateCarouselCandidate(style = COMPLETE_YOUR_CART_CAROUSEL_STYLE, title = title),
            retailerSession = { retailerSessionData },
            setting = SDUI_SLATE_CAROUSEL_261006,
        )
        val slate = slateConfiguration.slate
        if (slate != null) {
            return listOf(
                SDUICarouselComponentFactory.buildSlateComponent(
                    componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
                    header = SDUICarouselComponentFactory.SlateHeaderSpec(title = title),
                    itemsPerView = slate.sizing.itemsPerView,
                    peekNextPercent = slate.sizing.peekNextPercent,
                    action = slate.action,
                    tiles = tiles,
                    loggingData = loggingData,
                    settingName = slateConfiguration.settingName,
                ),
            )
        }

        val carouselComponent = SDUICarouselComponentFactory.buildComponent(
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
            carouselStyle = COMPLETE_YOUR_CART_CAROUSEL_STYLE,
            tiles = tiles,
            includeSDUITextSiblings = sduiTextSiblingDualWriter.isEnabled(),
            text = SDUICarouselComponentFactory.TextSpec(
                title = SDUITextFactory.createSDUIText(
                    content = title,
                    type = TextStyleType.PAGE_HEADER,
                    color = ColorTokenKey.CORE_TEXT_PRIMARY,
                ),
            ),
            loggingData = loggingData,
            settingName = slateConfiguration.settingName,
        )

        return listOf(carouselComponent)
    }
}

internal data class FairePaySetupCompleteCompleteYourCartData(
    override val recommenderClassName: String? = null,
    override val recoveryKeys: List<BrandForEnrichment>,
    val tileDataByBrand: Map<Token<BRAND>, BrandHighlightTileData>,
    val requestId: String,
) : RecommenderDataWithBrandTiles {
    override val identifier: String? = null
    override val onClickEventName: String? = FAIRE_PAY_SETUP_COMPLETE_COMPLETE_YOUR_CART_PRODUCTS_CAROUSEL
    override val type: ComponentType? = null
}
