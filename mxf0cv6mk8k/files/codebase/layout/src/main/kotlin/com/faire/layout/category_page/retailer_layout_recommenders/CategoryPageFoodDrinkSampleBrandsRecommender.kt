package com.faire.layout.category_page.retailer_layout_recommenders

import com.faire.category.CategoryTreeService
import com.faire.common.SupportArticle
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.OnClickEventNames.CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL
import com.faire.layout.OnClickEventNames.CATEGORY_PAGE_SAMPLE_BRANDS_CAROUSEL
import com.faire.layout.SampleV2LayoutUpdater
import com.faire.layout.category_page.constants.ApparelCategoryPageLayoutPriorities.SAMPLE_BRANDS
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LayoutElementRecommenderDataInterface
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RetailerLayoutRecommender
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.CategoryTreeNodeMetadata
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.CATEGORY_PAGE
import com.faire.proto.data.LayoutElement.Placement.BELOW_BREADCRUMB
import com.faire.proto.data.LayoutElement.Platform.APP
import com.faire.proto.data.LayoutElement.Platform.WEB
import com.faire.proto.data.LayoutElement.Type.SAMPLE_REQUEST_CAROUSEL
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.samples.CoreSamplesSettings.RETAILER_MAX_MONTHLY_SAMPLE_REQUESTS
import com.faire.samples.RetailerBrandSampleEligibilityChecker
import com.faire.samples.RetailerSampleProgramEnrollmentChecker
import com.faire.samples.SampleBrandsRecommender
import com.faire.samples.sampleLandingPage
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SAMPLES_RETAILER)

/**
 * Recommends the Sample Brands carousel on category pages.
 */
@Singleton
@TagProductArea(ProductArea.SAMPLES_RETAILER)
internal class CategoryPageFoodDrinkSampleBrandsRecommender @Inject internal constructor(
    private val env: Env,
    private val retailerBrandSampleEligibilityChecker: RetailerBrandSampleEligibilityChecker,
    private val settings: Settings,
    private val layoutElementTranslator: LayoutElementTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val sampleBrandsRecommender: SampleBrandsRecommender,
    private val categoryTreeService: CategoryTreeService,
    private val retailerSampleProgramEnrollmentChecker: RetailerSampleProgramEnrollmentChecker,
    private val sampleV2LayoutUpdater: SampleV2LayoutUpdater,
) : RetailerLayoutRecommender() {
    override val config = RecommenderConfig(shuffleTokens = true)

    override fun recommend(context: LayoutCalculatorContext, retailerToken: Token<RETAILER>): List<LayoutElement> {
        if (!retailerSampleProgramEnrollmentChecker.canAccessSampleProgram(retailerToken)) {
            return listOf()
        }

        val minBrandNumber = if (env.isTest) TEST_MIN_BRANDS else MIN_BRANDS
        val retailer = layoutEntitiesProvider.getLayoutRetailer(retailerToken) ?: return listOf()
        val recommenderRetailer = RecommenderRetailer.fromLayoutRetailer(retailer)

        val urlFactory = urlFactoryBuilderProvider.get().build(true)
        val ctaLinkByPlatform = mapOf(
            APP to urlFactory.supportArticle(SupportArticle.RETAILER_SAMPLES).toString(),
            // web doesn't need the full url
            WEB to urlFactory.sampleLandingPage().encodedPath,
        )

        return categoryTreeService.getTree(retailerToken)
            .findC1sMatchingGroup(CategoryTreeNodeMetadata.CategoryGroup.FOOD_AND_BEVERAGE)
            .map { category ->
                buildLayoutElements(
                    ctaLinkByPlatform = ctaLinkByPlatform,
                    retailer = recommenderRetailer,
                    pathIdentifier = category.pathIdentifier!!,
                    minBrandNumber = minBrandNumber,
                )
            }.flatten()
    }

    override fun updateOrRemoveElement(context: LayoutCompilerContext, layoutElement: LayoutElement): LayoutElement? {
        val canBeViewedSamplesBrandTokens = retailerBrandSampleEligibilityChecker.canViewSamplesFromBrands(
            retailerToken = context.retailerToken,
            brandTokens = layoutElement.tokens.map { it.toToken() },
            skipOrderabilityChecks = true, // Same filtering is applied downstream in LayoutElementDataConverter
        )
            .filterValues { it.canViewSamplesFromBrand }
            .keys
            .take(MAX_BRANDS)
            .map { it.id }

        val minBrandNumber = if (env.isTest) TEST_MIN_BRANDS else MIN_BRANDS
        if (canBeViewedSamplesBrandTokens.size < minBrandNumber) return null

        return sampleV2LayoutUpdater.updateForSampleV2(layoutElement.copy(tokens = canBeViewedSamplesBrandTokens))
    }

    /**
     * Suppresses the sample brands carousel when a "buy from samples" carousel is also present on the
     * page, since the two carousels conflict. This runs for every request regardless of whether other
     * recommenders on the page have migrated to SDUI.
     */
    override fun finalAdjustment(
        context: LayoutCompilerContext,
        ownData: LayoutElementRecommenderDataInterface,
        allRecommenderData: List<RecommenderData>,
    ): LayoutElementRecommenderDataInterface? {
        val hasBuyFromSamplesElement = allRecommenderData.any {
            it.onClickEventName == CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL
        }
        return if (hasBuyFromSamplesElement) null else ownData
    }

    private fun buildLayoutElements(
        ctaLinkByPlatform: Map<LayoutElement.Platform, String>,
        retailer: RecommenderRetailer,
        pathIdentifier: String,
        minBrandNumber: Int,
    ): List<LayoutElement> {
        val rankedBrandTokens = sampleBrandsRecommender.recommend(
            retailer = retailer,
            maxBrands = MAX_BRANDS * 2, // fetch more brands and then filter samples brands in updateOrRemoveElement()
            minBrands = minBrandNumber,
            sourceName = javaClass.simpleName,
            pathIdentifier = pathIdentifier,
        )

        if (rankedBrandTokens == null || rankedBrandTokens.size < minBrandNumber) {
            logger.warn(
                "CategoryPageFoodDrinkSampleBrandsRecommender does not have enough recommended brands" +
                    " for ${retailer.token} in $pathIdentifier",
            )
            return listOf()
        }

        val onClickEventName = getOnClickEventName(pathIdentifier)

        return ctaLinkByPlatform.map { (platform, ctaLink) ->
            LayoutElement(
                mainText = layoutElementTranslator.get("layout.sample_brands_category_page_carousel.main_text"),
                displayPage = CATEGORY_PAGE,
                categoryPageIdentifier = pathIdentifier,
                type = SAMPLE_REQUEST_CAROUSEL,
                priority = SAMPLE_BRANDS,
                placement = BELOW_BREADCRUMB,
                descriptionText = layoutElementTranslator.get(
                    "layout.sample_brands_category_page_carousel.description_text",
                    settings.get(RETAILER_MAX_MONTHLY_SAMPLE_REQUESTS),
                ),
                ctaText = layoutElementTranslator.get("layout.sample_brands_category_page_carousel.cta_text"),
                ctaLink = ctaLink,
                onClickEventName = onClickEventName,
                retailerIdentifier = retailer.token.id,
                backgroundColor = "#F6EEE4",
                tokens = rankedBrandTokens.map { it.id },
                platform = platform,
                loggingData = ComponentLoggingData(
                    componentContainerDefinition = ComponentContainerDefinitionConverter
                        .getComponentContainerDefinition(onClickEventName),
                ),
            )
        }
    }

    companion object {
        const val TEST_MIN_BRANDS = 5
        const val MIN_BRANDS = 10
        const val MAX_BRANDS = 25

        fun getOnClickEventName(pathIdentifier: String): String {
            return CATEGORY_PAGE_SAMPLE_BRANDS_CAROUSEL + "_" + pathIdentifier
        }
    }
}
