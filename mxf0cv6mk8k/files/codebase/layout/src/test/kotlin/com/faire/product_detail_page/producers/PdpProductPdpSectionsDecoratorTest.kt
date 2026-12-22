package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.FakeRetailerSessionData
import com.faire.localization.LocaleKey
import com.faire.product_listing_quality.ExperimentationStatus
import com.faire.product_listing_quality.ListingQualityProductExperimentation
import com.faire.product_listing_quality.suggestion.PdpSectionsAppliedMetric
import com.faire.product_listing_quality.suggestion.PdpSectionsAppliedMetric.Arm
import com.faire.product_listing_quality.suggestion.PdpSectionsAppliedMetric.Labels
import com.faire.product_listing_quality.suggestion.PdpSectionsSuggestionTestFixtures
import com.faire.product_listing_quality.suggestion.PdpSectionsSuggestionTestFixtures.CONTRACT_LIVE_PRODUCT
import com.faire.product_listing_quality.suggestion.PdpSectionsSuggestionTestFixtures.CONTRACT_OPTION_A
import com.faire.product_listing_quality.suggestion.PdpSectionsSuggestionTestFixtures.CONTRACT_OPTION_B
import com.faire.product_listing_quality.suggestion.PdpSectionsSuggestionTestFixtures.CONTRACT_PRODUCT_TOKEN
import com.faire.product_listing_quality.suggestion.PdpSectionsSuggestionTestFixtures.CONTRACT_SUGGESTION
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.PdpSectionsSuggestion
import com.faire.product_listing_quality.suggestion.RecordingAppliedSuggestionRecorder
import com.faire.product_listing_quality.suggestion.SuggestionCandidate
import com.faire.proto.data.CategorizedInformation
import com.faire.proto.data.CategoryInformationSection
import com.faire.proto.data.PdpCategoryInformationSectionType
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_DETAILS
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_DIMENSIONS_AND_WEIGHT
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_INGREDIENTS
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_PRODUCT_DESCRIPTION
import com.faire.proto.data.PdpCategoryInformationSectionType.PDP_CATEGORY_INFORMATION_SECTION_TYPE_UNKNOWN
import com.faire.proto.data.Product
import com.faire.proto.data.ProductPageResponse.PdpProduct
import com.faire.proto.data.UserTranslatedString
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.PdpSectionsRecommendation
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val REQUEST_ID = "request-id"
private const val EDITED_SKU = "CC-HOT-5OZ-V2"
private const val LIVE_DESCRIPTION_ANALYTICS_ID = "live-description"
private const val LIVE_DETAILS_ANALYTICS_ID = "live-details"
private val MODEL_VERSION = PdpSectionsRecommendation.ModelVersion.FORMATTED_ATTRIBUTES_V1
private val LIVE_DESCRIPTION_SECTION = CategoryInformationSection(
    type = PDP_CATEGORY_INFORMATION_SECTION_TYPE_PRODUCT_DESCRIPTION,
    analyticsId = LIVE_DESCRIPTION_ANALYTICS_ID,
)
private val LIVE_DETAILS_SECTION = CategoryInformationSection(
    type = PDP_CATEGORY_INFORMATION_SECTION_TYPE_DETAILS,
    analyticsId = LIVE_DETAILS_ANALYTICS_ID,
)
private val LIVE_CATEGORY_SPECIFIC_INFO = CategorizedInformation(
    sections = listOf(LIVE_DESCRIPTION_SECTION, LIVE_DETAILS_SECTION),
)

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@ExtendWith(TestMetricsExtension::class)
internal class PdpProductPdpSectionsDecoratorTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val sessionData = FakeRetailerSessionData(retailerToken)
    private val listingQualityProductExperimentation = mockk<ListingQualityProductExperimentation>()
    private val recorder = RecordingAppliedSuggestionRecorder()

    private val decorator = PdpProductExperimentationDecorator(
        listingQualityProductExperimentation = listingQualityProductExperimentation,
        settings = mockk<Settings>(relaxed = true),
        appliedSuggestionRecorder = recorder,
    )

    @Test
    fun `when retailer is in treatment, serves pdp sections after the live description`() {
        enablePdpSections()

        val result = decorate()

        val sections = result.categorySpecificInfo!!.sections
        assertThat(sections.map { it.type }).containsExactly(
            PDP_CATEGORY_INFORMATION_SECTION_TYPE_PRODUCT_DESCRIPTION,
            PDP_CATEGORY_INFORMATION_SECTION_TYPE_DETAILS,
            PDP_CATEGORY_INFORMATION_SECTION_TYPE_INGREDIENTS,
            PDP_CATEGORY_INFORMATION_SECTION_TYPE_DIMENSIONS_AND_WEIGHT,
        )
        assertThat(sections.first()).isEqualTo(LIVE_DESCRIPTION_SECTION)
        with(sections[1]) {
            assertThat(analyticsId).isNotEqualTo(LIVE_DETAILS_ANALYTICS_ID)
            assertThat(analyticsData).isEqualTo(pdpSectionsAnalyticsData(PDP_CATEGORY_INFORMATION_SECTION_TYPE_DETAILS))
        }
        assertThat(pdpSectionsCandidates()).containsExactly(pdpSectionsCandidate(isRendered = true))
        assertAppliedMetric(Arm.TREATMENT)
    }

    @Test
    fun `when retailer is in control, leaves the product unchanged and records a control candidate`() {
        enablePdpSections(enabledModelVersions = listOf())
        val product = pdpProduct()

        val result = decorate(product = product)

        assertThat(result).isEqualTo(product)
        assertThat(pdpSectionsCandidates()).containsExactly(pdpSectionsCandidate(isRendered = false))
        assertAppliedMetric(Arm.NOT_TREATMENT)
    }

    @Test
    fun `when the suggestion is invalid, keeps live sections and records no candidate`() {
        enablePdpSections()
        val blankLabel = CONTRACT_SUGGESTION.copy(
            sections = CONTRACT_SUGGESTION.sections.map { section ->
                section.copy(rows = section.rows.map { it.copy(label = "") })
            },
        )

        val result = decorate(pdpSections = blankLabel)

        assertLiveSectionsServed(result)
    }

    @Test
    fun `when the source no longer matches the live product, keeps live sections and records no candidate`() {
        enablePdpSections()
        val editedProduct = CONTRACT_LIVE_PRODUCT.copy(
            options = listOf(CONTRACT_OPTION_A.copy(brandCode = EDITED_SKU), CONTRACT_OPTION_B),
        )

        val result = decorate(liveProduct = editedProduct)

        assertLiveSectionsServed(result)
    }

    @Test
    fun `when the request locale does not match the suggestion, keeps live sections and records no candidate`() {
        enablePdpSections()

        val result = decorate(localeKey = LocaleKey.FRENCH)

        assertLiveSectionsServed(result)
    }

    @Test
    fun `when a section type is unknown, still serves it as UNKNOWN`() {
        enablePdpSections()
        val unknownType = CONTRACT_SUGGESTION.copy(
            sections = listOf(CONTRACT_SUGGESTION.sections.first().copy(type = PDP_CATEGORY_INFORMATION_SECTION_TYPE_UNKNOWN)),
        )

        val result = decorate(pdpSections = unknownType)

        with(result.categorySpecificInfo!!.sections.last()) {
            assertThat(type).isEqualTo(PDP_CATEGORY_INFORMATION_SECTION_TYPE_UNKNOWN)
            assertThat(analyticsData).isEqualTo(pdpSectionsAnalyticsData(PDP_CATEGORY_INFORMATION_SECTION_TYPE_UNKNOWN))
        }
        assertThat(pdpSectionsCandidates()).containsExactly(pdpSectionsCandidate(isRendered = true))
    }

    @Test
    fun `when the product has no live category sections, serves only pdp sections in treatment`() {
        enablePdpSections()

        val result = decorate(product = pdpProduct(categorySpecificInfo = null))

        assertThat(result.categorySpecificInfo!!.sections.map { it.type }).containsExactly(
            PDP_CATEGORY_INFORMATION_SECTION_TYPE_DETAILS,
            PDP_CATEGORY_INFORMATION_SECTION_TYPE_INGREDIENTS,
            PDP_CATEGORY_INFORMATION_SECTION_TYPE_DIMENSIONS_AND_WEIGHT,
        )
    }

    private fun enablePdpSections(
        enabledModelVersions: List<PdpSectionsRecommendation.ModelVersion> = listOf(MODEL_VERSION),
    ) {
        every { listingQualityProductExperimentation.getAllExperiments() } returns ExperimentationStatus(
            retailerToken = retailerToken,
            enabledHisModelVersions = listOf(),
            enabledFocusModelVersions = listOf(),
            enabledPdpSectionsModelVersions = enabledModelVersions,
        )
    }

    private fun decorate(
        product: PdpProduct = pdpProduct(),
        pdpSections: PdpSectionsSuggestion = CONTRACT_SUGGESTION,
        liveProduct: Product = CONTRACT_LIVE_PRODUCT,
        localeKey: LocaleKey = LocaleKey.ENGLISH,
    ): PdpProduct = decorator.decorate(
        pdpProduct = product,
        applicableSuggestion = PdpSectionsSuggestionTestFixtures.applicableOnPdp(
            suggestion = ProductContentSuggestion(
                productToken = CONTRACT_PRODUCT_TOKEN.toToken(),
                pdpSections = pdpSections,
            ),
            product = liveProduct,
            localeKey = localeKey,
        ),
        localeKey = localeKey,
        sessionData = sessionData,
        requestId = REQUEST_ID,
        servesVerticalImagery = false,
    )

    private fun pdpProduct(
        categorySpecificInfo: CategorizedInformation? = LIVE_CATEGORY_SPECIFIC_INFO,
    ): PdpProduct = PdpProduct(
        token = CONTRACT_PRODUCT_TOKEN,
        name = UserTranslatedString("Hot sauce"),
        categorySpecificInfo = categorySpecificInfo,
    )

    private fun assertLiveSectionsServed(result: PdpProduct) {
        assertThat(result.categorySpecificInfo).isEqualTo(LIVE_CATEGORY_SPECIFIC_INFO)
        assertThat(pdpSectionsCandidates()).isEmpty()
        assertThatMetric(PdpSectionsAppliedMetric)
            .withAnyLabels()
            .recordedNoMetrics()
    }

    private fun assertAppliedMetric(arm: Arm) {
        assertThatMetric(PdpSectionsAppliedMetric)
            .withLabels(Labels.ARM withValue arm)
            .hasCountOf(1)
    }

    private fun pdpSectionsCandidates(): List<SuggestionCandidate> =
        recorder.calls.single().candidates.filter { it.type == SuggestionCandidate.Type.PDP_SECTIONS }

    private fun pdpSectionsCandidate(isRendered: Boolean): SuggestionCandidate = SuggestionCandidate(
        type = SuggestionCandidate.Type.PDP_SECTIONS,
        modelVersion = MODEL_VERSION.name,
        variant = if (isRendered) SuggestionCandidate.Variant.TREATMENT else SuggestionCandidate.Variant.CONTROL,
        outcome = if (isRendered) SuggestionCandidate.Outcome.RENDERED else SuggestionCandidate.Outcome.NOT_RENDERED,
        reason = if (isRendered) SuggestionCandidate.Reason.APPLIED else SuggestionCandidate.Reason.CONTROL,
        assign = true,
    )

    private fun pdpSectionsAnalyticsData(type: PdpCategoryInformationSectionType): String =
        """{"source":"pdp_sections","model_version":"${MODEL_VERSION.name}","section_type":"${type.name}"}"""
}
