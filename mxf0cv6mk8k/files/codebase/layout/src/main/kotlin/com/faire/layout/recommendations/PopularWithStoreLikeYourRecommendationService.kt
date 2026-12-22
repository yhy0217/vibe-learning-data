package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.conductor.CoreConductorSetting.BUNDLED_FOI_BANNER_RP_PSLY_XP_261014
import com.faire.layout.LayoutSetting.PSLY_ASSIGNMENT_PLACEHOLDER_261030
import com.faire.layout.recommendations.metrics.PslyArm
import com.faire.layout.recommendations.metrics.PslyCarouselOutcomeMetric
import com.faire.layout.recommendations.metrics.PslyCarouselOutcomeMetric.Outcome
import com.faire.layout.recommendations.metrics.PslyRecommenderLatencyMetric
import com.faire.layout.recommendations.metrics.PslySurface
import com.faire.localization.StringTranslator
import com.faire.proto.data.LayoutElement
import com.faire.retailers.nux.NuxCarouselAvailabilityFilter
import com.faire.retailers.nux.NuxSignalsProductRecommendationsService
import com.faire.retailers.nux.NuxSignalsProductRecommendationsService.RecommendedProductData
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val PREDICTED_GNN_EVENT_SUFFIX = "rp"
private const val ASSIGNMENT_PLACEHOLDER_EVENT_SUFFIX = "assignment"

@Singleton
internal class PopularWithStoreLikeYourRecommendationService @Inject internal constructor(
    private val stringTranslator: StringTranslator,
    private val nuxSignalsProductRecommendationsService: NuxSignalsProductRecommendationsService,
    private val nuxCarouselAvailabilityFilter: NuxCarouselAvailabilityFilter,
    private val predictedGnnPslyAssignmentResolver: PredictedGnnPslyAssignmentResolver,
    private val predictedGnnPslyProductRetriever: PredictedGnnPslyProductRetriever,
    private val settings: Settings,
) {
    /**
     * Carousel payload independent of [LayoutElement] so the product-page and brand-page
     * recommenders can share data fetching.
     */
    data class Carousel(
        val mainText: String,
        val onClickEventName: String,
        val productTokens: List<Token<PRODUCT>>,
        val settingToAssignOnClientView: String?,
        val hiddenForExperiment: Boolean,
        val showSeeMoreCta: Boolean,
        val isPredictedGnn: Boolean,
    )

    fun resolveCarousel(
        retailerToken: Token<RETAILER>,
        currentProductToken: Token<PRODUCT>?,
        displayPage: LayoutElement.DisplayPage,
    ): Carousel? {
        val assignment = predictedGnnPslyAssignmentResolver.resolve(retailerToken)
        val settingToAssignOnClientView = BUNDLED_FOI_BANNER_RP_PSLY_XP_261014.name.takeIf { assignment.isEligible }

        val surface = PslySurface.from(displayPage)
        val recommendedProductData = trackLatencyForAssignedRetailer(assignment, surface) {
            getRecommendedProductData(assignment, retailerToken, currentProductToken, surface)
        }
        val availableProductTokens = recommendedProductData
            ?.let { nuxCarouselAvailabilityFilter.filterToAvailableProducts(it.productTokens) }
            .orEmpty()

        val isEligibleWithoutCarousel = settingToAssignOnClientView != null &&
            availableProductTokens.size < POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES
        recordCarouselTreatmentOutcome(assignment, displayPage, isEligibleWithoutCarousel)
        if (isEligibleWithoutCarousel && !settings.get(retailerToken, PSLY_ASSIGNMENT_PLACEHOLDER_261030)) return null
        val eventSuffix = if (isEligibleWithoutCarousel) {
            ASSIGNMENT_PLACEHOLDER_EVENT_SUFFIX
        } else {
            recommendedProductData?.eventSuffix ?: return null
        }

        return Carousel(
            mainText = stringTranslator.get("layout.api.popular_with_stores_like_yours_carousel.title"),
            onClickEventName = "${displayPage.name.lowercase()}_popular_with_stores_like_yours_$eventSuffix",
            productTokens = if (isEligibleWithoutCarousel) listOf() else availableProductTokens,
            settingToAssignOnClientView = settingToAssignOnClientView,
            hiddenForExperiment = isEligibleWithoutCarousel,
            showSeeMoreCta = assignment.isTreatment && !isEligibleWithoutCarousel,
            isPredictedGnn = assignment.isTreatment,
        )
    }

    fun resolveSeeMoreProductRecommendations(retailerToken: Token<RETAILER>): List<Token<PRODUCT>>? {
        val assignment = predictedGnnPslyAssignmentResolver.resolve(retailerToken)
        if (!assignment.isTreatment) return null

        return getRecommendedProductData(
            assignment,
            retailerToken,
            currentProductToken = null,
            surface = PslySurface.SEE_MORE,
        )
            ?.let { nuxCarouselAvailabilityFilter.filterToAvailableProducts(it.productTokens) }
    }

    private fun recordCarouselTreatmentOutcome(
        assignment: PredictedGnnPslyAssignmentResolver.Assignment,
        displayPage: LayoutElement.DisplayPage,
        isEligibleWithoutCarousel: Boolean,
    ) {
        if (!assignment.isTreatment) return
        PslyCarouselOutcomeMetric.increment(
            PslyCarouselOutcomeMetric.Labels.SURFACE withValue PslySurface.from(displayPage),
            PslyCarouselOutcomeMetric.Labels.OUTCOME withValue
                if (isEligibleWithoutCarousel) Outcome.TOO_FEW_PRODUCTS else Outcome.GNN_SERVED,
        )
    }

    private fun getRecommendedProductData(
        assignment: PredictedGnnPslyAssignmentResolver.Assignment,
        retailerToken: Token<RETAILER>,
        currentProductToken: Token<PRODUCT>?,
        surface: PslySurface,
    ): RecommendedProductData? {
        if (!assignment.isTreatment) {
            return nuxSignalsProductRecommendationsService
                .getStoreTypeBasedRecommendedProductsGlobalModel(retailerToken, currentProductToken)
        }

        return RecommendedProductData(
            eventSuffix = PREDICTED_GNN_EVENT_SUFFIX,
            productTokens = nuxSignalsProductRecommendationsService.shufflePredictedGnnRecommendations(
                retrievedProductTokens = predictedGnnPslyProductRetriever.retrieve(retailerToken, surface),
                currentProductToken = currentProductToken,
            ),
        )
    }

    private fun <T> trackLatencyForAssignedRetailer(
        assignment: PredictedGnnPslyAssignmentResolver.Assignment,
        surface: PslySurface,
        block: () -> T,
    ): T {
        if (!assignment.isEligible) return block()
        return PslyRecommenderLatencyMetric.trackExecutionTime(
            listOf(
                PslyRecommenderLatencyMetric.Labels.ARM withValue assignment.toArm(),
                PslyRecommenderLatencyMetric.Labels.SURFACE withValue surface,
            ),
            block,
        )
    }

    private fun PredictedGnnPslyAssignmentResolver.Assignment.toArm(): PslyArm =
        if (isTreatment) PslyArm.TREATMENT else PslyArm.CONTROL

    companion object {
        /**
         * Minimum number of tiles required for the carousel to render. Shared by the product-page and
         * brand-page recommenders so the two stay in lockstep.
         */
        const val POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES = 10
    }
}
