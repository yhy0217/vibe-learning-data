package com.faire.layout_compiler.layout_enrichment

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.category.CategoryPathIdentifiers.CUSTOM_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.LOCAL_PRODUCTS
import com.faire.category.CategoryUrlIds
import com.faire.common.UrlFactory
import com.faire.common.UrlFactory.Companion.FILTERS_INSIDER
import com.faire.common.associateWithNotNullValues
import com.faire.common.flattenRoundRobin
import com.faire.common.getRelative
import com.faire.common.toToken
import com.faire.images.ProductImageViews
import com.faire.images.productImageCandidatesWithOptionFallback
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.MarketSpecialsRecommenderHelper
import com.faire.layout.retailers.bestAddressCountry
import com.faire.layout.retailers.bestAddressState
import com.faire.layout.searchPageUrl
import com.faire.layout.selectProductPrimaryImage
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderDataWithImageFanTiles
import com.faire.layout_compiler.layout_enrichment.ImageFanTileLayoutElementDataPopulator.Companion.CATEGORY_IMAGE_FAN_TOKEN_PREFIX
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.BRAND_INSIGHTS_BRAND_SALE
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.BRAND_INSIGHTS_NEW
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.BRAND_INSIGHTS_NEW_TO_FAIRE_SOURCE
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.BRAND_INSIGHTS_PAGE
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.BRAND_INSIGHTS_PRODUCT_SALE
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.COMPLETE_THE_CART
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.CUSTOM_CATEGORY
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.INSIDER_HUB
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.LOCAL_CATEGORY
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.SEARCH
import com.faire.layout_compiler.layout_enrichment.ShortcutTokenType.TRENDS
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.proto.data.Category
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2
import com.faire.proto.data.LayoutElementImageFanTile
import com.faire.proto.data.LayoutElementImageFanTile.JumpToBrandPageTile
import com.faire.proto.data.LayoutElementImageFanTile.JumpToBrandPageTile.JumpToType
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.VisualNavigationCategoryTile
import com.faire.retailers.insider.InsiderSettingV2.INSIDER_SURFACE_COLOR
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.images.ProductImageOrderingAndSelection as ProductImages

private const val INSIDER_HUB_FALLBACK_FRONT_IMAGE_URL =
    "https://cdn.faire.com/fastly/9eec3b6f332521b674762cca9f4b8e3a893fead1147cb80b5f62c5f6aa318fb5.png"
private const val INSIDER_HUB_FALLBACK_BACK_IMAGE_URL =
    "https://cdn.faire.com/fastly/bbf57e79188647e8a322038012e1e4ed5706afa3314750f1c4c5e4f49f2c3894.png"
private const val CUSTOM_HUB_FALLBACK_FRONT_IMAGE_URL =
    "https://cdn.faire.com/fastly/9fc067072be59dbadd8210598b59b748759463ea6e8a0802b4a8753e70d410f8.png"
private const val CUSTOM_HUB_FALLBACK_BACK_IMAGE_URL =
    "https://cdn.faire.com/fastly/e144c1e62e951ca7fa38925209b326f07e00477ffce966b6c8c6f067eca1fb1e.png"

@Singleton
internal class ShortcutImageFanTilePopulator @Inject constructor(
    private val categoryPopulator: ImageFanTileLayoutElementDataPopulator,
    private val categoryCtaLinkUtil: CategoryCtaLinkUtil,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val sduiNavigationLinkResolver: SDUINavigationLinkResolver,
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
) : ImageFanTilePopulator {
    override fun toLayoutElementImageFanTileMap(
        context: LayoutCompilerContext,
        recommenderData: RecommenderDataWithImageFanTiles,
    ): Map<String, LayoutElementImageFanTile> {
        val maxImages = categoryPopulator.getMaxImages()
        return context.getEffectiveRecoveryKeys(recommenderData).associateWithNotNullValues { token ->
            toLayoutElementImageFanTile(token = token, context = context, recommenderData = recommenderData, maxImages = maxImages)
        }
    }

    private fun toLayoutElementImageFanTile(
        token: String,
        context: LayoutCompilerContext,
        recommenderData: RecommenderDataWithImageFanTiles,
        maxImages: Int,
    ): LayoutElementImageFanTile? {
        if (token.startsWith(CATEGORY_IMAGE_FAN_TOKEN_PREFIX)) {
            return categoryPopulator.toCategoryLayoutElementImageFanTile(
                token = token,
                context = context,
                recommenderData = recommenderData,
                maxImages = maxImages,
            )
        }
        return when (val type = ShortcutTokenType.entries.firstOrNull { token.startsWith(it.prefix) }) {
            LOCAL_CATEGORY -> toLocalLayoutElementImageFanTile(token, context, maxImages)
            CUSTOM_CATEGORY -> toCustomLayoutElementImageFanTile(token, context, maxImages)
            SEARCH -> toSearchLayoutElementImageFanTile(token, context, maxImages)
            BRAND_INSIGHTS_NEW,
            BRAND_INSIGHTS_PRODUCT_SALE,
            BRAND_INSIGHTS_BRAND_SALE,
            BRAND_INSIGHTS_NEW_TO_FAIRE_SOURCE,
            COMPLETE_THE_CART,
            -> toJumpToBrandLayoutElementImageFanTile(token, maxImages, type)
            BRAND_INSIGHTS_PAGE -> toBrandInsightPageLinkLayoutElementImageFanTile(token, maxImages)
            TRENDS -> toTrendsLayoutElementImageFanTile(token, maxImages)
            INSIDER_HUB -> toInsiderHubLayoutElementImageFanTile(token, maxImages)
            null -> null
        }
    }

    private fun toLocalLayoutElementImageFanTile(
        token: String,
        context: LayoutCompilerContext,
        maxImages: Int,
    ): LayoutElementImageFanTile? {
        val navigateToCategory = context.navigationTree.findCategoryByPathIdentifier(
            pathIdentifier = LOCAL_PRODUCTS,
        ) ?: return null

        val titleAndSubtitle = getLocalHubShortcutTitleAndSubtitle(
            country = context.retailer?.bestAddressCountry(),
            state = context.retailer?.bestAddressState(),
        )

        return toNavigationNodeLayoutElementImageFanTile(
            token = token,
            navigateToCategory = navigateToCategory,
            context = context,
            maxImages = maxImages,
            name = titleAndSubtitle.title,
            subtitle = titleAndSubtitle.subtitle,
            fallbackImages = listOf(),
        )
    }

    private fun toCustomLayoutElementImageFanTile(
        token: String,
        context: LayoutCompilerContext,
        maxImages: Int,
    ): LayoutElementImageFanTile? {
        val navigateToCategory = context.navigationTree.findCategoryByPathIdentifier(
            pathIdentifier = CUSTOM_PRODUCTS,
        ) ?: return null

        return toNavigationNodeLayoutElementImageFanTile(
            token = token,
            navigateToCategory = navigateToCategory,
            context = context,
            maxImages = maxImages,
            name = navigateToCategory.name ?: return null,
            subtitle = stringTranslator.get("layout.homepage.shortcut.custom.subtitle"),
            fallbackImages = listOf(
                Image(url = CUSTOM_HUB_FALLBACK_FRONT_IMAGE_URL, altText = null),
                Image(url = CUSTOM_HUB_FALLBACK_BACK_IMAGE_URL, altText = null),
            ),
        )
    }

    private fun toNavigationNodeLayoutElementImageFanTile(
        token: String,
        navigateToCategory: Category,
        context: LayoutCompilerContext,
        maxImages: Int,
        name: String,
        subtitle: String?,
        fallbackImages: List<Image>,
    ): LayoutElementImageFanTile? {
        val ctaLinkUrl = categoryCtaLinkUtil.getCtaLinkUrl(
            categories = context.navigationTree.findPathCategoriesByPathIdentifier(navigateToCategory.pathIdentifier!!),
        ) ?: return null

        val productTokensPart = token.substringAfter(HOME_PAGE_SHORTCUTS_PRODUCT_TOKENS, "")
        val productImages = if (productTokensPart.isNotEmpty()) {
            getImagesFromProductTokens(productTokensPart.split(","), maxImages)
        } else {
            listOf()
        }
        val images = productImages.ifEmpty { fallbackImages }

        return LayoutElementImageFanTile(
            ctaLink = ctaLinkUrl.getRelative(),
            textColor = null,
            backgroundColor = null,
            images = images.take(maxImages),
            visualNavigationCategoryTile = VisualNavigationCategoryTile(
                name = name,
                categoryPathIdentifier = navigateToCategory.pathIdentifier,
                subtitle = subtitle,
            ),
        )
    }

    private fun toTrendsLayoutElementImageFanTile(token: String, maxImages: Int): LayoutElementImageFanTile {
        val productTokensPart = token.substringAfter(HOME_PAGE_SHORTCUTS_PRODUCT_TOKENS, "")

        val ctaLink = sduiNavigationLinkResolver.resolveLink(
            urlFactoryBuilderProvider.get()
                .build(viewOnTheWeb = true)
                .categoryPage(CategoryUrlIds.C1_TRENDING_PRODUCTS),
        )

        val images = if (productTokensPart.isNotEmpty()) {
            val productTokens = productTokensPart.split(",")
            getImagesFromProductTokens(productTokens, maxImages)
        } else {
            val trendImageFront = Image(
                url = "https://cdn.faire.com/fastly/68ab53d8ece8ffce8fb5f3bd2da50cb04a7d2130f5bedc8b1662337f71e9d080.jpeg",
                altText = null,
            )
            val trendImageBack = Image(
                url = "https://cdn.faire.com/fastly/4562b54dccff8d26a5adfce637119d671b4bf924971b6ddf8cf985f2fabdc7b7.jpeg",
                altText = null,
            )
            listOf(trendImageFront, trendImageBack)
        }

        return LayoutElementImageFanTile(
            ctaLink = ctaLink,
            textColor = null,
            backgroundColor = null,
            images = images,
            visualNavigationCategoryTile = VisualNavigationCategoryTile(
                name = stringTranslator.get("categories.trending"),
                categoryPathIdentifier = null,
                subtitle = null,
            ),
        )
    }

    private fun toInsiderHubLayoutElementImageFanTile(token: String, maxImages: Int): LayoutElementImageFanTile {
        val productTokensPart = token.substringAfter(HOME_PAGE_SHORTCUTS_PRODUCT_TOKENS, "")
        val ctaLink = sduiNavigationLinkResolver.resolveLink(
            urlFactoryBuilderProvider.get()
                .build(viewOnTheWeb = true)
                .categoryPageWithFilterQueryParams(
                    categoryUrlId = CategoryUrlIds.C1_BESTSELLERS,
                    filterQueryParams = FILTERS_INSIDER,
                ),
        )
        val productImages = if (productTokensPart.isNotEmpty()) {
            getImagesFromProductTokens(productTokensPart.split(","), maxImages)
        } else {
            listOf()
        }
        val images = productImages.ifEmpty {
            listOf(
                Image(url = INSIDER_HUB_FALLBACK_FRONT_IMAGE_URL, altText = null),
                Image(url = INSIDER_HUB_FALLBACK_BACK_IMAGE_URL, altText = null),
            ).take(maxImages)
        }
        return LayoutElementImageFanTile(
            ctaLink = ctaLink,
            textColor = null,
            backgroundColor = "#" + settings.get(INSIDER_SURFACE_COLOR),
            images = images,
            visualNavigationCategoryTile = VisualNavigationCategoryTile(
                name = stringTranslator.get("layout.homepage.shortcut.insider.label"),
                categoryPathIdentifier = null,
                subtitle = stringTranslator.get("layout.homepage.shortcut.insider.subtitle"),
            ),
        )
    }

    private fun toBrandInsightPageLinkLayoutElementImageFanTile(
        token: String,
        maxImages: Int,
    ): LayoutElementImageFanTile? {
        val updatesCountAndProductTokens = token.split(BRAND_INSIGHTS_PAGE.prefix).last()
        val updateCountString = updatesCountAndProductTokens.substringAfter(INSIGHT_COUNT)
            .substringBefore("|")

        val updateCount = updateCountString.toIntOrNull() ?: return null

        val productTokens = updatesCountAndProductTokens.split(HOME_PAGE_SHORTCUTS_PRODUCT_TOKENS).last().split(",")
        val validatedImages = getImagesFromProductTokens(productTokens, maxImages)

        val ctaLink = sduiNavigationLinkResolver.resolveLink(
            urlFactoryBuilderProvider.get()
                .build(viewOnTheWeb = true)
                .myBrandsUpdates(),
        )

        return LayoutElementImageFanTile(
            ctaLink = ctaLink,
            images = validatedImages,
            brandInsightPageLinkTile = LayoutElementImageFanTile.BrandInsightPageLinkTile(
                updateCount = if (updateCount > 0) {
                    updateCount
                } else {
                    null
                },
            ),
        )
    }

    private fun toJumpToBrandLayoutElementImageFanTile(
        token: String,
        maxImages: Int,
        type: ShortcutTokenType,
    ): LayoutElementImageFanTile? {
        val brandTokenAndProductTokens = token.split(type.prefix).last()
        val brandToken = brandTokenAndProductTokens.split(HOME_PAGE_SHORTCUTS_PRODUCT_TOKENS).first()
        val productTokens = brandTokenAndProductTokens.split(HOME_PAGE_SHORTCUTS_PRODUCT_TOKENS).last().split(",")
        val brandName = layoutEntitiesProvider.getLayoutBrands(listOf(brandToken.toToken())).first().name
        val validatedImages = getImagesFromProductTokens(productTokens, maxImages)

        val unformattedLink = when (type) {
            COMPLETE_THE_CART, BRAND_INSIGHTS_BRAND_SALE -> urlFactoryBuilderProvider.get()
                .build(viewOnTheWeb = true)
                .brandPage(brandToken.toToken())
            BRAND_INSIGHTS_PRODUCT_SALE -> urlFactoryBuilderProvider.get()
                .build(viewOnTheWeb = true)
                .brandPageWithSale(brandToken.toToken())
            BRAND_INSIGHTS_NEW -> urlFactoryBuilderProvider.get()
                .build(viewOnTheWeb = true)
                .brandPageWithNewArrivals(brandToken.toToken())
            BRAND_INSIGHTS_NEW_TO_FAIRE_SOURCE -> urlFactoryBuilderProvider.get()
                .build(viewOnTheWeb = true)
                .brandPage(brandToken.toToken())

            SEARCH, BRAND_INSIGHTS_PAGE, LOCAL_CATEGORY, CUSTOM_CATEGORY, TRENDS, INSIDER_HUB -> null
        }

        val ctaLink = unformattedLink?.let { sduiNavigationLinkResolver.resolveLink(it) }

        val jumpToType = when (type) {
            COMPLETE_THE_CART -> JumpToType.COMPLETE_YOUR_CART
            BRAND_INSIGHTS_NEW -> JumpToType.BRAND_INSIGHT_NEW_PRODUCTS
            BRAND_INSIGHTS_PRODUCT_SALE -> JumpToType.BRAND_INSIGHT_PRODUCT_LEVEL_SALE
            BRAND_INSIGHTS_BRAND_SALE -> JumpToType.BRAND_INSIGHT_BRAND_LEVEL_SALE
            BRAND_INSIGHTS_NEW_TO_FAIRE_SOURCE -> JumpToType.BRAND_INSIGHT_NEW_TO_FAIRE_SOURCE

            SEARCH, BRAND_INSIGHTS_PAGE, LOCAL_CATEGORY, CUSTOM_CATEGORY, TRENDS, INSIDER_HUB -> null
        }

        val subtext = when (type) {
            COMPLETE_THE_CART -> stringTranslator.get("layout.homepage_shortcuts.complete_the_cart.subtitle")
            BRAND_INSIGHTS_NEW -> stringTranslator.get("layout.homepage_shortcuts.brand_insights.subtitle")
            BRAND_INSIGHTS_PRODUCT_SALE -> stringTranslator.get("layout.homepage_shortcuts.brand_insights.sale.subtitle")
            BRAND_INSIGHTS_BRAND_SALE -> stringTranslator.get("layout.homepage_shortcuts.brand_insights.sale.subtitle")
            BRAND_INSIGHTS_NEW_TO_FAIRE_SOURCE -> stringTranslator.get("layout.homepage_shortcuts.faire_source.subtitle")

            SEARCH, BRAND_INSIGHTS_PAGE, LOCAL_CATEGORY, CUSTOM_CATEGORY, TRENDS, INSIDER_HUB -> null
        }

        return LayoutElementImageFanTile(
            ctaLink = ctaLink,
            images = validatedImages,
            jumpToBrandPageTile = JumpToBrandPageTile(
                brandToken = brandToken,
                brandName = brandName,
                jumpToType = jumpToType,
                subtext = subtext,
            ),
        )
    }

    private fun toSearchLayoutElementImageFanTile(
        token: String,
        context: LayoutCompilerContext,
        maxImages: Int,
    ): LayoutElementImageFanTile? {
        val queryAndProductTokens = token.split(SEARCH.prefix).last()
        val query = queryAndProductTokens.split(HOME_PAGE_SHORTCUTS_PRODUCT_TOKENS).first()
        val productTokens = queryAndProductTokens.split(HOME_PAGE_SHORTCUTS_PRODUCT_TOKENS).last().split(",")

        val bestImages = getImagesFromProductTokens(productTokens, maxImages)

        val filterKeys = if (context.displayPage == FAIRE_MARKET_HOMEPAGE_V2) {
            MarketSpecialsRecommenderHelper.MAKER_SPECIAL_FILTERS
        } else {
            null
        }
        val link = sduiNavigationLinkResolver.resolveLink(
            urlFactoryBuilderProvider.get().build(viewOnTheWeb = true).searchPageUrl(
                query = query,
                disableSpellCheck = false,
                filterKeys = filterKeys,
            ),
        )

        val displayQuery = if (stringTranslator.getLocaleKey().language == LocaleKey.GERMAN.language) {
            query
        } else {
            query.lowercase().replaceFirstChar { it.uppercaseChar() }
        }

        return LayoutElementImageFanTile(
            ctaLink = link,
            images = bestImages,
            searchTile = LayoutElementImageFanTile.SearchTile(query = displayQuery),
        )
    }

    private fun getImagesFromProductTokens(
        productTokens: List<String>,
        maxImages: Int,
    ): List<Image> {
        val products = layoutEntitiesProvider.getLayoutProducts(productTokens.map { it.toToken() })
        val bestImages = products.mapNotNull { it.selectProductPrimaryImage() }.take(maxImages)

        return if (bestImages.size == maxImages) {
            bestImages
        } else {
            products.map { it.getProductMediaImages(maxImages) }.flattenRoundRobin().take(maxImages)
        }
    }

    private fun LayoutProduct.getProductMediaImages(maxImages: Int): List<Image> {
        return ProductImages.orderImages(
            candidates = productImageCandidatesWithOptionFallback(
                directProductImages = images,
                optionImages = options.flatMap { option -> option.images },
            ),
            ordering = ProductImages.Ordering.PRODUCT_MEDIA,
            imageView = ProductImageViews.protoImage,
        ).take(maxImages)
    }

    private fun getLocalShortcutTitle(country: Country?, state: LegacyStateOrProvince?): String {
        if (state != null) {
            val stateKey = getLegacyStateStringKey(state)
            return stringTranslator.get(stateKey)
        }

        val countryKey = when (country) {
            Country.USA -> "layout.homepage_shortcuts.based_in_country_brands.us"
            Country.CAN -> "layout.homepage_shortcuts.based_in_country_brands.canada"
            Country.AUS -> "layout.homepage_shortcuts.based_in_country_brands.australia"
            Country.AUT -> "layout.homepage_shortcuts.based_in_country_brands.austria"
            Country.BEL -> "layout.homepage_shortcuts.based_in_country_brands.belgium"
            Country.CHE -> "layout.homepage_shortcuts.based_in_country_brands.switzerland"
            Country.DEU -> "layout.homepage_shortcuts.based_in_country_brands.germany"
            Country.DNK -> "layout.homepage_shortcuts.based_in_country_brands.denmark"
            Country.ESP -> "layout.homepage_shortcuts.based_in_country_brands.spain"
            Country.FIN -> "layout.homepage_shortcuts.based_in_country_brands.finland"
            Country.FRA -> "layout.homepage_shortcuts.based_in_country_brands.france"
            Country.IRL -> "layout.homepage_shortcuts.based_in_country_brands.ireland"
            Country.ITA -> "layout.homepage_shortcuts.based_in_country_brands.italy"
            Country.LUX -> "layout.homepage_shortcuts.based_in_country_brands.luxembourg"
            Country.NLD -> "layout.homepage_shortcuts.based_in_country_brands.netherlands"
            Country.NOR -> "layout.homepage_shortcuts.based_in_country_brands.norway"
            Country.SWE -> "layout.homepage_shortcuts.based_in_country_brands.sweden"
            Country.GBR -> "layout.homepage_shortcuts.based_in_country_brands.uk"
            else -> "layout.homepage_shortcuts.based_in_country_brands.generic"
        }
        return stringTranslator.get(countryKey)
    }

    private fun getLocalHubShortcutTitleAndSubtitle(
        country: Country?,
        state: LegacyStateOrProvince?,
    ): LocalShortcutTitleAndSubtitle {
        val locationString = getLocalShortcutTitle(country = country, state = state)

        return LocalShortcutTitleAndSubtitle(
            title = stringTranslator.get("categories.local"),
            subtitle = locationString,
        )
    }

    private data class LocalShortcutTitleAndSubtitle(
        val title: String,
        val subtitle: String,
    )

    private fun getLegacyStateStringKey(state: LegacyStateOrProvince): String {
        return when (state) {
            LegacyStateOrProvince.AL -> "layout.homepage_shortcuts.based_in_state_brands.alabama"
            LegacyStateOrProvince.AK -> "layout.homepage_shortcuts.based_in_state_brands.alaska"
            LegacyStateOrProvince.AZ -> "layout.homepage_shortcuts.based_in_state_brands.arizona"
            LegacyStateOrProvince.AR -> "layout.homepage_shortcuts.based_in_state_brands.arkansas"
            LegacyStateOrProvince.CA -> "layout.homepage_shortcuts.based_in_state_brands.california"
            LegacyStateOrProvince.CO -> "layout.homepage_shortcuts.based_in_state_brands.colorado"
            LegacyStateOrProvince.CT -> "layout.homepage_shortcuts.based_in_state_brands.connecticut"
            LegacyStateOrProvince.DE -> "layout.homepage_shortcuts.based_in_state_brands.delaware"
            LegacyStateOrProvince.DC -> "layout.homepage_shortcuts.based_in_state_brands.district_of_columbia"
            LegacyStateOrProvince.FL -> "layout.homepage_shortcuts.based_in_state_brands.florida"
            LegacyStateOrProvince.GA -> "layout.homepage_shortcuts.based_in_state_brands.georgia"
            LegacyStateOrProvince.HI -> "layout.homepage_shortcuts.based_in_state_brands.hawaii"
            LegacyStateOrProvince.ID -> "layout.homepage_shortcuts.based_in_state_brands.idaho"
            LegacyStateOrProvince.IL -> "layout.homepage_shortcuts.based_in_state_brands.illinois"
            LegacyStateOrProvince.IN -> "layout.homepage_shortcuts.based_in_state_brands.indiana"
            LegacyStateOrProvince.IA -> "layout.homepage_shortcuts.based_in_state_brands.iowa"
            LegacyStateOrProvince.KS -> "layout.homepage_shortcuts.based_in_state_brands.kansas"
            LegacyStateOrProvince.KY -> "layout.homepage_shortcuts.based_in_state_brands.kentucky"
            LegacyStateOrProvince.LA -> "layout.homepage_shortcuts.based_in_state_brands.louisiana"
            LegacyStateOrProvince.ME -> "layout.homepage_shortcuts.based_in_state_brands.maine"
            LegacyStateOrProvince.MD -> "layout.homepage_shortcuts.based_in_state_brands.maryland"
            LegacyStateOrProvince.MA -> "layout.homepage_shortcuts.based_in_state_brands.massachusetts"
            LegacyStateOrProvince.MI -> "layout.homepage_shortcuts.based_in_state_brands.michigan"
            LegacyStateOrProvince.MN -> "layout.homepage_shortcuts.based_in_state_brands.minnesota"
            LegacyStateOrProvince.MS -> "layout.homepage_shortcuts.based_in_state_brands.mississippi"
            LegacyStateOrProvince.MO -> "layout.homepage_shortcuts.based_in_state_brands.missouri"
            LegacyStateOrProvince.MT -> "layout.homepage_shortcuts.based_in_state_brands.montana"
            LegacyStateOrProvince.NE -> "layout.homepage_shortcuts.based_in_state_brands.nebraska"
            LegacyStateOrProvince.NV -> "layout.homepage_shortcuts.based_in_state_brands.nevada"
            LegacyStateOrProvince.NH -> "layout.homepage_shortcuts.based_in_state_brands.new_hampshire"
            LegacyStateOrProvince.NJ -> "layout.homepage_shortcuts.based_in_state_brands.new_jersey"
            LegacyStateOrProvince.NM -> "layout.homepage_shortcuts.based_in_state_brands.new_mexico"
            LegacyStateOrProvince.NY -> "layout.homepage_shortcuts.based_in_state_brands.new_york"
            LegacyStateOrProvince.NC -> "layout.homepage_shortcuts.based_in_state_brands.north_carolina"
            LegacyStateOrProvince.ND -> "layout.homepage_shortcuts.based_in_state_brands.north_dakota"
            LegacyStateOrProvince.OH -> "layout.homepage_shortcuts.based_in_state_brands.ohio"
            LegacyStateOrProvince.OK -> "layout.homepage_shortcuts.based_in_state_brands.oklahoma"
            LegacyStateOrProvince.OR -> "layout.homepage_shortcuts.based_in_state_brands.oregon"
            LegacyStateOrProvince.PA -> "layout.homepage_shortcuts.based_in_state_brands.pennsylvania"
            LegacyStateOrProvince.PR -> "layout.homepage_shortcuts.based_in_state_brands.puerto_rico"
            LegacyStateOrProvince.RI -> "layout.homepage_shortcuts.based_in_state_brands.rhode_island"
            LegacyStateOrProvince.SC -> "layout.homepage_shortcuts.based_in_state_brands.south_carolina"
            LegacyStateOrProvince.SD -> "layout.homepage_shortcuts.based_in_state_brands.south_dakota"
            LegacyStateOrProvince.TN -> "layout.homepage_shortcuts.based_in_state_brands.tennessee"
            LegacyStateOrProvince.TX -> "layout.homepage_shortcuts.based_in_state_brands.texas"
            LegacyStateOrProvince.UT -> "layout.homepage_shortcuts.based_in_state_brands.utah"
            LegacyStateOrProvince.VT -> "layout.homepage_shortcuts.based_in_state_brands.vermont"
            LegacyStateOrProvince.VA -> "layout.homepage_shortcuts.based_in_state_brands.virginia"
            LegacyStateOrProvince.WA -> "layout.homepage_shortcuts.based_in_state_brands.washington"
            LegacyStateOrProvince.WV -> "layout.homepage_shortcuts.based_in_state_brands.west_virginia"
            LegacyStateOrProvince.WI -> "layout.homepage_shortcuts.based_in_state_brands.wisconsin"
            LegacyStateOrProvince.WY -> "layout.homepage_shortcuts.based_in_state_brands.wyoming"

            LegacyStateOrProvince.AB -> "layout.homepage_shortcuts.based_in_state_brands.alberta"
            LegacyStateOrProvince.BC -> "layout.homepage_shortcuts.based_in_state_brands.british_columbia"
            LegacyStateOrProvince.MB -> "layout.homepage_shortcuts.based_in_state_brands.manitoba"
            LegacyStateOrProvince.NB -> "layout.homepage_shortcuts.based_in_state_brands.new_brunswick"
            LegacyStateOrProvince.NL -> "layout.homepage_shortcuts.based_in_state_brands.newfoundland"
            LegacyStateOrProvince.NS -> "layout.homepage_shortcuts.based_in_state_brands.nova_scotia"
            LegacyStateOrProvince.NT -> "layout.homepage_shortcuts.based_in_state_brands.northwest_territories"
            LegacyStateOrProvince.NU -> "layout.homepage_shortcuts.based_in_state_brands.nunavut"
            LegacyStateOrProvince.ON -> "layout.homepage_shortcuts.based_in_state_brands.ontario"
            LegacyStateOrProvince.PE -> "layout.homepage_shortcuts.based_in_state_brands.prince_edward_island"
            LegacyStateOrProvince.QC -> "layout.homepage_shortcuts.based_in_state_brands.quebec"
            LegacyStateOrProvince.SK -> "layout.homepage_shortcuts.based_in_state_brands.saskatchewan"
            LegacyStateOrProvince.YT -> "layout.homepage_shortcuts.based_in_state_brands.yukon"
        }
    }

    companion object {
        const val HOME_PAGE_SHORTCUTS_PRODUCT_TOKENS = "P_TOKENS:"
        const val INSIGHT_COUNT = "INSIGHT_COUNT:"
    }
}

internal enum class ShortcutTokenType(val prefix: String) {
    LOCAL_CATEGORY("localCategory:"),
    CUSTOM_CATEGORY("customCategory:"),
    SEARCH("search:"),
    BRAND_INSIGHTS_PAGE("insightPageLink:"),
    BRAND_INSIGHTS_NEW("brandInsightNew:"),
    BRAND_INSIGHTS_PRODUCT_SALE("brandInsightProductSale:"),
    BRAND_INSIGHTS_BRAND_SALE("brandInsightBrandSale:"),
    COMPLETE_THE_CART("completeCart:"),
    TRENDS("trends:"),
    BRAND_INSIGHTS_NEW_TO_FAIRE_SOURCE("brandInsightNewToFaireSource:"),
    INSIDER_HUB("insider_hub:"),
}
