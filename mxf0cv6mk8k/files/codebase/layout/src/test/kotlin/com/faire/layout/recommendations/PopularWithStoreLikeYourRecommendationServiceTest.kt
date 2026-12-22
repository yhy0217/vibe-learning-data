package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.conductor.CoreConductorSetting.BUNDLED_FOI_BANNER_RP_PSLY_XP_261014
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.layout.LayoutSetting.PSLY_ASSIGNMENT_PLACEHOLDER_261030
import com.faire.layout.recommendations.PopularWithStoreLikeYourRecommendationService.Companion.POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES
import com.faire.layout.recommendations.metrics.PslyArm
import com.faire.layout.recommendations.metrics.PslyCarouselOutcomeMetric
import com.faire.layout.recommendations.metrics.PslyCarouselOutcomeMetric.Outcome
import com.faire.layout.recommendations.metrics.PslyRecommenderLatencyMetric
import com.faire.layout.recommendations.metrics.PslySurface
import com.faire.localization.StringTranslator
import com.faire.proto.data.LayoutElement
import com.faire.retailers.nux.NuxCarouselAvailabilityFilter
import com.faire.retailers.nux.NuxSignalsProductRecommendationsService
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
@ExtendWith(TestMetricsExtension::class)
internal class PopularWithStoreLikeYourRecommendationServiceTest {
    private val stringTranslator: StringTranslator = mockk(relaxed = true)
    private val nuxSignalsProductRecommendationsService: NuxSignalsProductRecommendationsService = mockk(relaxed = true)
    private val nuxCarouselAvailabilityFilter: NuxCarouselAvailabilityFilter = mockk()
    private val predictedGnnPslyAssignmentResolver: PredictedGnnPslyAssignmentResolver = mockk()
    private val predictedGnnPslyProductRetriever: PredictedGnnPslyProductRetriever = mockk()
    private val settings: Settings = mockk()
    private val service = PopularWithStoreLikeYourRecommendationService(
        stringTranslator = stringTranslator,
        nuxSignalsProductRecommendationsService = nuxSignalsProductRecommendationsService,
        nuxCarouselAvailabilityFilter = nuxCarouselAvailabilityFilter,
        predictedGnnPslyAssignmentResolver = predictedGnnPslyAssignmentResolver,
        predictedGnnPslyProductRetriever = predictedGnnPslyProductRetriever,
        settings = settings,
    )

    private val ineligible = PredictedGnnPslyAssignmentResolver.Assignment(isEligible = false, isTreatment = false)
    private val control = PredictedGnnPslyAssignmentResolver.Assignment(isEligible = true, isTreatment = false)
    private val treatment = PredictedGnnPslyAssignmentResolver.Assignment(isEligible = true, isTreatment = true)

    init {
        every { nuxCarouselAvailabilityFilter.filterToAvailableProducts(any()) } answers { firstArg() }
        every { predictedGnnPslyAssignmentResolver.resolve(any()) } returns ineligible
        every { settings.get(any<Token<RETAILER>>(), PSLY_ASSIGNMENT_PLACEHOLDER_261030) } returns true
    }

    private val retailerToken = Token.generate<RETAILER>()
    private val productToken = Token.generate<PRODUCT>()

    @Test
    fun `resolveCarousel returns null when no recommendations available`() {
        every {
            nuxSignalsProductRecommendationsService.getStoreTypeBasedRecommendedProductsGlobalModel(retailerToken, productToken)
        } returns null

        val result = service.resolveCarousel(
            retailerToken = retailerToken,
            currentProductToken = productToken,
            displayPage = LayoutElement.DisplayPage.PRODUCT_PAGE,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `resolveCarousel returns carousel with main text, click event name, and product tokens`() {
        val recommendedProductData = givenRecommendations(currentProductToken = productToken, eventSuffix = "gst", productCount = 3)
        every { stringTranslator.get("layout.api.popular_with_stores_like_yours_carousel.title") } returns "Popular with stores like yours"

        val result = service.resolveCarousel(
            retailerToken = retailerToken,
            currentProductToken = productToken,
            displayPage = LayoutElement.DisplayPage.PRODUCT_PAGE,
        )

        with(result!!) {
            assertThat(mainText).isEqualTo("Popular with stores like yours")
            assertThat(onClickEventName).isEqualTo("product_page_popular_with_stores_like_yours_gst")
            assertThat(productTokens).containsExactlyElementsOf(recommendedProductData.productTokens)
        }
    }

    @Test
    fun `resolveCarousel excludes products that are no longer available`() {
        val available1 = Token.generate<PRODUCT>()
        val unavailable = Token.generate<PRODUCT>()
        val available2 = Token.generate<PRODUCT>()
        every {
            nuxSignalsProductRecommendationsService.getStoreTypeBasedRecommendedProductsGlobalModel(retailerToken, productToken)
        } returns NuxSignalsProductRecommendationsService.RecommendedProductData(
            eventSuffix = "gst",
            productTokens = listOf(available1, unavailable, available2),
        )
        every {
            nuxCarouselAvailabilityFilter.filterToAvailableProducts(listOf(available1, unavailable, available2))
        } returns listOf(available1, available2)
        every { stringTranslator.get(any()) } returns "Popular with stores like yours"

        val result = service.resolveCarousel(
            retailerToken = retailerToken,
            currentProductToken = productToken,
            displayPage = LayoutElement.DisplayPage.PRODUCT_PAGE,
        )

        assertThat(result!!.productTokens).containsExactly(available1, available2)
    }

    @Test
    fun `resolveCarousel uses the display page in the click event name`() {
        givenRecommendations(currentProductToken = null, eventSuffix = "sqst", productCount = 1)
        every { stringTranslator.get(any()) } returns "Popular with stores like yours"

        val brandPage = service.resolveCarousel(
            retailerToken = retailerToken,
            currentProductToken = null,
            displayPage = LayoutElement.DisplayPage.BRAND_PAGE,
        )

        assertThat(brandPage!!.onClickEventName).isEqualTo("brand_page_popular_with_stores_like_yours_sqst")
    }

    @Test
    fun `resolveCarousel serves shuffled predicted GNN products without the store type lists in treatment`() {
        val retrieved = List(POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES) { Token.generate<PRODUCT>() }
        val shuffled = retrieved.reversed()
        every { predictedGnnPslyAssignmentResolver.resolve(retailerToken) } returns treatment
        every { predictedGnnPslyProductRetriever.retrieve(retailerToken, PslySurface.PRODUCT_PAGE) } returns retrieved
        every {
            nuxSignalsProductRecommendationsService.shufflePredictedGnnRecommendations(retrieved, productToken)
        } returns shuffled
        every { stringTranslator.get(any()) } returns "Popular with stores like yours"

        val result = service.resolveCarousel(
            retailerToken = retailerToken,
            currentProductToken = productToken,
            displayPage = LayoutElement.DisplayPage.PRODUCT_PAGE,
        )

        with(result!!) {
            assertThat(onClickEventName).isEqualTo("product_page_popular_with_stores_like_yours_rp")
            assertThat(productTokens).containsExactlyElementsOf(shuffled)
        }
        verify(exactly = 0) {
            nuxSignalsProductRecommendationsService.getStoreTypeBasedRecommendedProductsGlobalModel(any(), any())
        }
    }

    @Test
    fun `resolveCarousel offers the see more button to treatment retailers with a carousel`() {
        val retrieved = List(POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES) { Token.generate<PRODUCT>() }
        every { predictedGnnPslyAssignmentResolver.resolve(retailerToken) } returns treatment
        every { predictedGnnPslyProductRetriever.retrieve(retailerToken, PslySurface.BRAND_PAGE) } returns retrieved
        every { nuxSignalsProductRecommendationsService.shufflePredictedGnnRecommendations(retrieved, null) } returns retrieved

        val result = service.resolveCarousel(retailerToken, null, LayoutElement.DisplayPage.BRAND_PAGE)

        assertThat(result!!.showSeeMoreCta).isTrue()
    }

    @Test
    fun `resolveCarousel does not offer the see more button when treatment retrieves too few products`() {
        val retrieved = List(POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES - 1) { Token.generate<PRODUCT>() }
        every { predictedGnnPslyAssignmentResolver.resolve(retailerToken) } returns treatment
        every { predictedGnnPslyProductRetriever.retrieve(retailerToken, PslySurface.BRAND_PAGE) } returns retrieved
        every { nuxSignalsProductRecommendationsService.shufflePredictedGnnRecommendations(retrieved, null) } returns retrieved

        val result = service.resolveCarousel(retailerToken, null, LayoutElement.DisplayPage.BRAND_PAGE)

        assertThat(result!!.showSeeMoreCta).isFalse()
    }

    @Test
    fun `resolveCarousel marks treatment carousels as predicted GNN`() {
        val retrieved = List(POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES) { Token.generate<PRODUCT>() }
        every { predictedGnnPslyAssignmentResolver.resolve(retailerToken) } returns treatment
        every { predictedGnnPslyProductRetriever.retrieve(retailerToken, PslySurface.BRAND_PAGE) } returns retrieved
        every { nuxSignalsProductRecommendationsService.shufflePredictedGnnRecommendations(retrieved, null) } returns retrieved

        val result = service.resolveCarousel(retailerToken, null, LayoutElement.DisplayPage.BRAND_PAGE)

        assertThat(result!!.isPredictedGnn).isTrue()
    }

    @Test
    fun `resolveCarousel does not mark control carousels as predicted GNN`() {
        givenRecommendations(
            currentProductToken = null,
            eventSuffix = "gst",
            productCount = POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES,
        )
        every { predictedGnnPslyAssignmentResolver.resolve(retailerToken) } returns control

        val result = service.resolveCarousel(retailerToken, null, LayoutElement.DisplayPage.BRAND_PAGE)

        assertThat(result!!.isPredictedGnn).isFalse()
    }

    @Test
    fun `resolveCarousel does not offer the see more button to control retailers`() {
        givenRecommendations(
            currentProductToken = null,
            eventSuffix = "gst",
            productCount = POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES,
        )
        every { predictedGnnPslyAssignmentResolver.resolve(retailerToken) } returns control

        val result = service.resolveCarousel(retailerToken, null, LayoutElement.DisplayPage.BRAND_PAGE)

        assertThat(result!!.showSeeMoreCta).isFalse()
    }

    @Test
    fun `resolveCarousel excludes unavailable products in treatment`() {
        val available = List(POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES) { Token.generate<PRODUCT>() }
        val unavailable = Token.generate<PRODUCT>()
        val retrieved = available + unavailable
        every { predictedGnnPslyAssignmentResolver.resolve(retailerToken) } returns treatment
        every { predictedGnnPslyProductRetriever.retrieve(retailerToken, PslySurface.BRAND_PAGE) } returns retrieved
        every {
            nuxSignalsProductRecommendationsService.shufflePredictedGnnRecommendations(retrieved, null)
        } returns retrieved
        every { nuxCarouselAvailabilityFilter.filterToAvailableProducts(retrieved) } returns available
        every { stringTranslator.get(any()) } returns "Popular with stores like yours"

        val result = service.resolveCarousel(
            retailerToken = retailerToken,
            currentProductToken = null,
            displayPage = LayoutElement.DisplayPage.BRAND_PAGE,
        )

        assertThat(result!!.productTokens).containsExactlyElementsOf(available)
    }

    @Test
    fun `resolveCarousel does not retrieve predicted GNN products when not in treatment`() {
        givenRecommendations(currentProductToken = productToken, eventSuffix = "gst", productCount = 1)
        every { stringTranslator.get(any()) } returns "Popular with stores like yours"

        service.resolveCarousel(
            retailerToken = retailerToken,
            currentProductToken = productToken,
            displayPage = LayoutElement.DisplayPage.PRODUCT_PAGE,
        )

        verify(exactly = 0) { predictedGnnPslyProductRetriever.retrieve(retailerToken, PslySurface.PRODUCT_PAGE) }
    }

    @Test
    fun `resolveCarousel asks the client to assign the setting on view for a control retailer`() {
        every { predictedGnnPslyAssignmentResolver.resolve(retailerToken) } returns control
        givenRecommendations(
            currentProductToken = productToken,
            eventSuffix = "gst",
            productCount = POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES,
        )

        val result = service.resolveCarousel(
            retailerToken = retailerToken,
            currentProductToken = productToken,
            displayPage = LayoutElement.DisplayPage.PRODUCT_PAGE,
        )

        assertThat(result!!.settingToAssignOnClientView).isEqualTo(BUNDLED_FOI_BANNER_RP_PSLY_XP_261014.name)
        assertThat(result.hiddenForExperiment).isFalse()
    }

    @Test
    fun `resolveCarousel returns a placeholder carousel for an eligible retailer with no recommendations`() {
        every { predictedGnnPslyAssignmentResolver.resolve(retailerToken) } returns control
        every {
            nuxSignalsProductRecommendationsService.getStoreTypeBasedRecommendedProductsGlobalModel(retailerToken, productToken)
        } returns null

        val result = service.resolveCarousel(
            retailerToken = retailerToken,
            currentProductToken = productToken,
            displayPage = LayoutElement.DisplayPage.PRODUCT_PAGE,
        )

        with(result!!) {
            assertThat(hiddenForExperiment).isTrue()
            assertThat(productTokens).isEmpty()
            assertThat(settingToAssignOnClientView).isEqualTo(BUNDLED_FOI_BANNER_RP_PSLY_XP_261014.name)
            assertThat(onClickEventName).isEqualTo("product_page_popular_with_stores_like_yours_assignment")
        }
    }

    @Test
    fun `resolveCarousel returns null for an eligible retailer with no recommendations when the placeholder feature toggle is off`() {
        every { predictedGnnPslyAssignmentResolver.resolve(retailerToken) } returns control
        every { settings.get(retailerToken, PSLY_ASSIGNMENT_PLACEHOLDER_261030) } returns false
        every {
            nuxSignalsProductRecommendationsService.getStoreTypeBasedRecommendedProductsGlobalModel(retailerToken, productToken)
        } returns null

        val result = service.resolveCarousel(
            retailerToken = retailerToken,
            currentProductToken = productToken,
            displayPage = LayoutElement.DisplayPage.PRODUCT_PAGE,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `resolveCarousel returns null for an eligible retailer with too few products when the placeholder feature toggle is off`() {
        every { predictedGnnPslyAssignmentResolver.resolve(retailerToken) } returns control
        every { settings.get(retailerToken, PSLY_ASSIGNMENT_PLACEHOLDER_261030) } returns false
        givenRecommendations(currentProductToken = productToken, eventSuffix = "gst", productCount = 1)

        val result = service.resolveCarousel(
            retailerToken = retailerToken,
            currentProductToken = productToken,
            displayPage = LayoutElement.DisplayPage.PRODUCT_PAGE,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `resolveCarousel returns a placeholder carousel when too few products are available in control`() {
        every { predictedGnnPslyAssignmentResolver.resolve(retailerToken) } returns control
        givenRecommendations(
            currentProductToken = productToken,
            eventSuffix = "gst",
            productCount = POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES,
        )
        every { nuxCarouselAvailabilityFilter.filterToAvailableProducts(any()) } answers {
            firstArg<List<Token<PRODUCT>>>().drop(1)
        }

        val result = service.resolveCarousel(
            retailerToken = retailerToken,
            currentProductToken = productToken,
            displayPage = LayoutElement.DisplayPage.PRODUCT_PAGE,
        )

        assertThat(result!!.hiddenForExperiment).isTrue()
        assertThat(result.productTokens).isEmpty()
    }

    @Test
    fun `resolveCarousel returns a placeholder carousel when treatment retrieves too few products`() {
        val retrieved = List(POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES - 1) { Token.generate<PRODUCT>() }
        every { predictedGnnPslyAssignmentResolver.resolve(retailerToken) } returns treatment
        every { predictedGnnPslyProductRetriever.retrieve(retailerToken, PslySurface.PRODUCT_PAGE) } returns retrieved
        every {
            nuxSignalsProductRecommendationsService.shufflePredictedGnnRecommendations(retrieved, productToken)
        } returns retrieved

        val result = service.resolveCarousel(
            retailerToken = retailerToken,
            currentProductToken = productToken,
            displayPage = LayoutElement.DisplayPage.PRODUCT_PAGE,
        )

        assertThat(result!!.hiddenForExperiment).isTrue()
        assertThat(result.settingToAssignOnClientView).isEqualTo(BUNDLED_FOI_BANNER_RP_PSLY_XP_261014.name)
    }

    @Test
    fun `resolveCarousel returns a placeholder carousel when treatment retrieval is empty`() {
        every { predictedGnnPslyAssignmentResolver.resolve(retailerToken) } returns treatment
        every { predictedGnnPslyProductRetriever.retrieve(retailerToken, PslySurface.PRODUCT_PAGE) } returns listOf()
        every {
            nuxSignalsProductRecommendationsService.shufflePredictedGnnRecommendations(listOf(), productToken)
        } returns listOf()

        val result = service.resolveCarousel(
            retailerToken = retailerToken,
            currentProductToken = productToken,
            displayPage = LayoutElement.DisplayPage.PRODUCT_PAGE,
        )

        assertThat(result!!.hiddenForExperiment).isTrue()
    }

    @Test
    fun `resolveCarousel does not ask the client to assign the setting for an ineligible retailer`() {
        givenRecommendations(currentProductToken = productToken, eventSuffix = "gst", productCount = 1)

        val result = service.resolveCarousel(
            retailerToken = retailerToken,
            currentProductToken = productToken,
            displayPage = LayoutElement.DisplayPage.PRODUCT_PAGE,
        )

        assertThat(result!!.settingToAssignOnClientView).isNull()
        assertThat(result.hiddenForExperiment).isFalse()
    }

    @Test
    fun `resolveSeeMoreProductRecommendations serves nothing to control`() {
        every { predictedGnnPslyAssignmentResolver.resolve(retailerToken) } returns control

        assertThat(service.resolveSeeMoreProductRecommendations(retailerToken)).isNull()
        verify(exactly = 0) { predictedGnnPslyProductRetriever.retrieve(retailerToken, PslySurface.SEE_MORE) }
    }

    @Test
    fun `resolveSeeMoreProductRecommendations serves nothing to ineligible retailers`() {
        assertThat(service.resolveSeeMoreProductRecommendations(retailerToken)).isNull()
        verify(exactly = 0) { predictedGnnPslyProductRetriever.retrieve(retailerToken, PslySurface.SEE_MORE) }
    }

    @Test
    fun `resolveSeeMoreProductRecommendations serves shuffled predicted GNN products that are still available in treatment`() {
        val available = Token.generate<PRODUCT>()
        val unavailable = Token.generate<PRODUCT>()
        val retrieved = listOf(available, unavailable)
        every { predictedGnnPslyAssignmentResolver.resolve(retailerToken) } returns treatment
        every { predictedGnnPslyProductRetriever.retrieve(retailerToken, PslySurface.SEE_MORE) } returns retrieved
        every {
            nuxSignalsProductRecommendationsService.shufflePredictedGnnRecommendations(retrieved, null)
        } returns retrieved.reversed()
        every { nuxCarouselAvailabilityFilter.filterToAvailableProducts(retrieved.reversed()) } returns listOf(available)

        assertThat(service.resolveSeeMoreProductRecommendations(retailerToken)).containsExactly(available)
    }

    @Test
    fun `resolveCarousel records GNN_SERVED for a treatment retailer with enough products`() {
        val retrieved = List(POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES) { Token.generate<PRODUCT>() }
        every { predictedGnnPslyAssignmentResolver.resolve(retailerToken) } returns treatment
        every { predictedGnnPslyProductRetriever.retrieve(retailerToken, PslySurface.PRODUCT_PAGE) } returns retrieved
        every {
            nuxSignalsProductRecommendationsService.shufflePredictedGnnRecommendations(retrieved, productToken)
        } returns retrieved

        service.resolveCarousel(retailerToken, productToken, LayoutElement.DisplayPage.PRODUCT_PAGE)

        assertOutcome(PslySurface.PRODUCT_PAGE, Outcome.GNN_SERVED)
    }

    @Test
    fun `resolveCarousel records TOO_FEW_PRODUCTS when treatment has fewer products than the carousel needs`() {
        val retrieved = List(POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES - 1) { Token.generate<PRODUCT>() }
        every { predictedGnnPslyAssignmentResolver.resolve(retailerToken) } returns treatment
        every { predictedGnnPslyProductRetriever.retrieve(retailerToken, PslySurface.BRAND_PAGE) } returns retrieved
        every {
            nuxSignalsProductRecommendationsService.shufflePredictedGnnRecommendations(retrieved, productToken)
        } returns retrieved

        service.resolveCarousel(retailerToken, productToken, LayoutElement.DisplayPage.BRAND_PAGE)

        assertOutcome(PslySurface.BRAND_PAGE, Outcome.TOO_FEW_PRODUCTS)
    }

    @Test
    fun `resolveCarousel records no outcome for a control retailer`() {
        every { predictedGnnPslyAssignmentResolver.resolve(retailerToken) } returns control
        givenRecommendations(
            currentProductToken = productToken,
            eventSuffix = "gst",
            productCount = POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES,
        )

        service.resolveCarousel(retailerToken, productToken, LayoutElement.DisplayPage.PRODUCT_PAGE)

        assertNoOutcome()
    }

    @Test
    fun `resolveCarousel records no outcome for an ineligible retailer`() {
        givenRecommendations(
            currentProductToken = productToken,
            eventSuffix = "gst",
            productCount = POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES,
        )

        service.resolveCarousel(retailerToken, productToken, LayoutElement.DisplayPage.PRODUCT_PAGE)

        assertNoOutcome()
    }

    @Test
    fun `resolveCarousel records the latency by arm and surface`() {
        every { predictedGnnPslyAssignmentResolver.resolve(retailerToken) } returns control
        givenRecommendations(
            currentProductToken = productToken,
            eventSuffix = "gst",
            productCount = POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES,
        )

        service.resolveCarousel(retailerToken, productToken, LayoutElement.DisplayPage.PRODUCT_PAGE)

        assertThatMetric(PslyRecommenderLatencyMetric)
            .withLabels(
                PslyRecommenderLatencyMetric.Labels.ARM withValue PslyArm.CONTROL,
                PslyRecommenderLatencyMetric.Labels.SURFACE withValue PslySurface.PRODUCT_PAGE,
            )
            .recordedAtLeastOneMetric()
    }

    @Test
    fun `resolveCarousel records no latency for an ineligible retailer`() {
        givenRecommendations(
            currentProductToken = productToken,
            eventSuffix = "gst",
            productCount = POPULAR_WITH_STORES_LIKE_YOURS_MIN_TILES,
        )

        service.resolveCarousel(retailerToken, productToken, LayoutElement.DisplayPage.PRODUCT_PAGE)

        assertThatMetric(PslyRecommenderLatencyMetric)
            .withLabels(
                PslyRecommenderLatencyMetric.Labels.ARM.withAnyValue,
                PslyRecommenderLatencyMetric.Labels.SURFACE.withAnyValue,
            )
            .recordedNoMetrics()
    }

    private fun assertOutcome(surface: PslySurface, outcome: Outcome) {
        assertThatMetric(PslyCarouselOutcomeMetric)
            .withLabels(
                PslyCarouselOutcomeMetric.Labels.SURFACE withValue surface,
                PslyCarouselOutcomeMetric.Labels.OUTCOME withValue outcome,
            )
            .hasCountOf(1)
    }

    private fun assertNoOutcome() {
        assertThatMetric(PslyCarouselOutcomeMetric)
            .withLabels(
                PslyCarouselOutcomeMetric.Labels.SURFACE.withAnyValue,
                PslyCarouselOutcomeMetric.Labels.OUTCOME.withAnyValue,
            )
            .recordedNoMetrics()
    }

    private fun givenRecommendations(
        currentProductToken: Token<PRODUCT>?,
        eventSuffix: String,
        productCount: Int,
    ): NuxSignalsProductRecommendationsService.RecommendedProductData {
        val data = NuxSignalsProductRecommendationsService.RecommendedProductData(
            eventSuffix = eventSuffix,
            productTokens = List(productCount) { Token.generate() },
        )
        every {
            nuxSignalsProductRecommendationsService.getStoreTypeBasedRecommendedProductsGlobalModel(retailerToken, currentProductToken)
        } returns data
        return data
    }
}
