package com.faire.layout.category_page.global_layout_recommenders

import com.faire.category.CategoryPathIdentifiers.FAIR_TRADE_FEDERATION
import com.faire.category.CategoryPathIdentifiers.MADE_IN_ITALY
import com.faire.common.toSnakeCaseIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.infra.FaireCdns.FASTLY_CDN_BASE_URL
import com.faire.layout.LayoutElementIdentifier
import com.faire.layout.OnClickEventNames.COMMUNITY_CATEGORY_BANNER_ON_CLICK_EVENT_NAME
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** Recommends the community category banner for category pages. */
@Singleton
@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
class CategoryPageCommunityCategoryBannerLayoutGlobalRecommender @Inject internal constructor(
    private val layoutElementTranslator: LayoutElementTranslator,
) : GlobalLayoutRecommender() {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                placement = LayoutElement.Placement.ABOVE_TITLE,
                type = LayoutElement.Type.COMMUNITY_CATEGORY_BANNER,
                mainText = layoutElementTranslator.get("layout.category_page_faire_trade_federation.title"),
                descriptionText = layoutElementTranslator.get("layout.category_page_faire_trade_federation.description"),
                ctaText = layoutElementTranslator.get("layout.category_page_faire_trade_federation.cta"),
                ctaLink = "https://www.fairtradefederation.org/fair-trade-federation-principles",
                platform = LayoutElement.Platform.WEB,
                backgroundColor = "#9B5A3F",
                mainTextColor = "#FFFFFF",
                ctaTextColor = "#FFFFFF",
                onClickEventName = COMMUNITY_CATEGORY_BANNER_ON_CLICK_EVENT_NAME,
                categoryPageIdentifier = FAIR_TRADE_FEDERATION,
                retailerIdentifier = LayoutElementIdentifier.ALL,
                displayPage = LayoutElement.DisplayPage.CATEGORY_PAGE,
                loggingData = ComponentLoggingData(
                    componentContainerDefinition = null, // Doesn't contain product or brand tiles
                ),
            ),
            LayoutElement(
                placement = LayoutElement.Placement.ABOVE_TITLE,
                type = LayoutElement.Type.COMMUNITY_CATEGORY_BANNER,
                mainText = layoutElementTranslator.get("layout.category_page_faire_trade_federation.title"),
                descriptionText = layoutElementTranslator.get("layout.category_page_faire_trade_federation.description"),
                ctaText = layoutElementTranslator.get("layout.category_page_faire_trade_federation.cta"),
                ctaLink = "https://www.fairtradefederation.org/fair-trade-federation-principles",
                platform = LayoutElement.Platform.WEB,
                backgroundColor = "#9B5A3F",
                mainTextColor = "#FFFFFF",
                ctaTextColor = "#FFFFFF",
                onClickEventName = COMMUNITY_CATEGORY_BANNER_ON_CLICK_EVENT_NAME,
                categoryPageIdentifier = FAIR_TRADE_FEDERATION.toSnakeCaseIdentifier(),
                retailerIdentifier = LayoutElementIdentifier.ALL,
                displayPage = LayoutElement.DisplayPage.CATEGORY_PAGE,
                loggingData = ComponentLoggingData(
                    componentContainerDefinition = null, // Doesn't contain product or brand tiles
                ),
            ),
            LayoutElement(
                placement = LayoutElement.Placement.ABOVE_TITLE,
                type = LayoutElement.Type.COMMUNITY_CATEGORY_BANNER,
                mainText = layoutElementTranslator.get("layout.category_page_made_in_italy.title"),
                descriptionText = layoutElementTranslator.get("layout.category_page_made_in_italy.description"),
                platform = LayoutElement.Platform.WEB,
                backgroundColor = "#000000",
                mainTextColor = "#FFFFFF",
                descriptionTextColor = "#FFFFFF",
                onClickEventName = COMMUNITY_CATEGORY_BANNER_ON_CLICK_EVENT_NAME,
                categoryPageIdentifier = MADE_IN_ITALY.toSnakeCaseIdentifier(),
                retailerIdentifier = LayoutElementIdentifier.ALL,
                displayPage = LayoutElement.DisplayPage.CATEGORY_PAGE,
                loggingData = ComponentLoggingData(
                    componentContainerDefinition = null, // Doesn't contain product or brand tiles
                ),
            ),
        )
    }

    override fun updateOrRemoveElement(context: LayoutCompilerContext, layoutElement: LayoutElement): LayoutElement? {
        return when (layoutElement.categoryPageIdentifier) {
            FAIR_TRADE_FEDERATION ->
                layoutElement.copy(
                    pageVariant = LayoutElement.PageVariant.ALL,
                    images = getFaireTradeFederationImages(),
                    titleIcon = Image(url = FAIR_TRADE_FEDERATION_TITLE_ICON),
                )
            FAIR_TRADE_FEDERATION.toSnakeCaseIdentifier() ->
                layoutElement.copy(
                    categoryPathIdentifier = FAIR_TRADE_FEDERATION.toSnakeCaseIdentifier(),
                    pageVariant = LayoutElement.PageVariant.ALL,
                    images = getFaireTradeFederationImages(),
                    titleIcon = Image(url = FAIR_TRADE_FEDERATION_TITLE_ICON),
                )
            MADE_IN_ITALY.toSnakeCaseIdentifier() ->
                layoutElement.copy(
                    categoryPathIdentifier = MADE_IN_ITALY.toSnakeCaseIdentifier(),
                    pageVariant = LayoutElement.PageVariant.ALL,
                    images = getMadeInItalyImages(),
                    titleIcon = null,
                )
            else -> null
        }
    }

    private fun getFaireTradeFederationImages(): List<Image> {
        return listOf(
            Image(url = FAIR_TRADE_FEDERATION_BACKGROUND_XLARGE_IMAGE_URL, type = Image.Type.XLARGE_DESKTOP),
            Image(url = FAIR_TRADE_FEDERATION_BACKGROUND_TABLET_DESKTOP_IMAGE_URL, type = Image.Type.DESKTOP),
            Image(url = FAIR_TRADE_FEDERATION_BACKGROUND_TABLET_DESKTOP_IMAGE_URL, type = Image.Type.TABLET),
            Image(url = FAIR_TRADE_FEDERATION_BACKGROUND_MOBILE_IMAGE_URL, type = Image.Type.MOBILE),
        )
    }

    private fun getMadeInItalyImages(): List<Image> {
        return listOf(
            Image(url = MADE_IN_ITALY_BACKGROUND_IMAGE_URL, type = Image.Type.XLARGE_DESKTOP),
            Image(url = MADE_IN_ITALY_BACKGROUND_IMAGE_URL, type = Image.Type.DESKTOP),
            Image(url = MADE_IN_ITALY_BACKGROUND_IMAGE_URL, type = Image.Type.TABLET),
            Image(url = MADE_IN_ITALY_BACKGROUND_IMAGE_URL, type = Image.Type.MOBILE),
        )
    }

    companion object {
        val FAIR_TRADE_FEDERATION_BACKGROUND_XLARGE_IMAGE_URL =
            "$FASTLY_CDN_BASE_URL/df991598801aedaaa11e08585deb1dc3f12cf5d0abeced141e823901f09388ca.jpeg"
        val FAIR_TRADE_FEDERATION_BACKGROUND_TABLET_DESKTOP_IMAGE_URL =
            "$FASTLY_CDN_BASE_URL/2e8d0907e1d1755aa791c8293cf9e156ed7377628641eee6b36317cddaead9a1.jpeg"
        val FAIR_TRADE_FEDERATION_BACKGROUND_MOBILE_IMAGE_URL =
            "$FASTLY_CDN_BASE_URL/ed5261176886756cead41316fd77c9956009d8ac54da817d8ea2742e1f4c134d.jpeg"
        val FAIR_TRADE_FEDERATION_TITLE_ICON =
            "$FASTLY_CDN_BASE_URL/96f7e11fbc8d5d92961e8d7e72c88dfd75011a9fc272e697cf33b56f40be3d30.png"
        val MADE_IN_ITALY_BACKGROUND_IMAGE_URL =
            "$FASTLY_CDN_BASE_URL/672fb9d3c71f5d1d04ca1cab42297b766b7e299a88d8bc60d399d212eb4c0733.png"
    }
}
