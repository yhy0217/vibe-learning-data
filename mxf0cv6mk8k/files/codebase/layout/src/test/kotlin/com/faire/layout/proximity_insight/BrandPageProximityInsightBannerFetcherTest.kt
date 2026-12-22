package com.faire.layout.proximity_insight

import com.faire.address.Country
import com.faire.brand_view.BrandViewBannerResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactoryTestFixture.createUrlFactoryBuilderProvider
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.brand_page.BrandStyleColorResolver
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.TextStyleType
import com.faire.proto.layout.LayoutBrand
import com.faire.proximity_insight.FakeProximityInsightDecisionRecorder
import com.faire.proximity_insight.ProximityInsightBannerVisibilityResolver
import com.faire.proximity_insight.ProximityInsightDecision
import com.faire.proximity_insight.ProximityInsightDecisionResolver
import com.faire.proximity_insight.ProximityInsightSuppressionReason.BLOCKED_BY_EXCLUSIVITY_IN_AREA
import com.faire.proximity_insight.ProximityInsightSuppressionReason.NEIGHBOUR_FOUND
import com.faire.proximity_insight.ProximityInsightSuppressionReason.WITHIN_EXCLUSIVITY_AGREEMENT
import com.faire.proximity_insight.ProximityInsightViewer
import com.faire.proximity_insight.ProximityInsightViewerProvider
import com.faire.proximity_insight.RecordedProximityInsightDecision
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BRAND_NAME = "Sunhouse Ceramics"

private const val WIDEST_SEARCH_RADIUS_KM = 59.4903

private val BASE_URL = "https://www.faire.com/".toHttpUrl()

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandPageProximityInsightBannerFetcherTest {
    private val brandToken = Token.generate<BRAND>()
    private val retailerToken = Token.generate<RETAILER>()
    private val sessionData = FakeRetailerSessionData(retailerToken = retailerToken)

    private val proximityInsightDecisionResolver = mockk<ProximityInsightDecisionResolver>()
    private val proximityInsightDecisionRecorder = FakeProximityInsightDecisionRecorder()
    private val proximityInsightBannerVisibilityResolver = mockk<ProximityInsightBannerVisibilityResolver>()
    private val proximityInsightViewerProvider = mockk<ProximityInsightViewerProvider>()
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider>()
    private val brandStyleColorResolver = mockk<BrandStyleColorResolver>()
    private val sessionDataProvider = mockk<SessionDataProvider>()

    private val fetcher = BrandPageProximityInsightBannerFetcher(
        proximityInsightDecisionResolver = proximityInsightDecisionResolver,
        proximityInsightDecisionRecorder = proximityInsightDecisionRecorder,
        proximityInsightBannerVisibilityResolver = proximityInsightBannerVisibilityResolver,
        proximityInsightViewerProvider = proximityInsightViewerProvider,
        layoutEntitiesProvider = layoutEntitiesProvider,
        brandStyleColorResolver = brandStyleColorResolver,
        sessionDataProvider = sessionDataProvider,
        stringTranslator = FakeEnglishStringTranslator(),
        urlFactoryBuilderProvider = createUrlFactoryBuilderProvider(BASE_URL, mockk(relaxed = true)),
    )

    @BeforeEach
    fun setUp() {
        every { sessionDataProvider.get() } returns sessionData
        givenDecision(firingDecision())
        givenBannerArm(shouldShowBanner = true)
        givenBrand()
        givenViewerCountry(Country.USA)
        givenBrandColor(null)
    }

    @Test
    fun `builds the banner copy from the brand name and asks clients to assign the experiment`() {
        with(fetcher.getBanner(brandToken)) {
            assertThat(bannerMessage).isEqualTo("Be the first to stock Sunhouse Ceramics in your area.")
            assertThat(bannerCtaText).isEqualTo("Learn more")
            assertThat(analyticsIdentifier).isEqualTo("proximityInsight")
            assertThat(settingToAssign).isEqualTo("SHOW_BRAND_PAGE_PROXIMITY_INSIGHT_BANNER_260914")
        }
    }

    @Test
    fun `builds the modal from the radius and window the decision actually used`() {
        val modal = fetcher.getBanner(brandToken).bannerCtaAction!!.openModalAction!!

        assertThat(modal.title).isEqualTo("Be the first to stock Sunhouse Ceramics in your area")

        val section = modal.contentSections.single()
        assertThat(section.analyticsIdentifier).isEqualTo("proximityInsightNoNearbyOrders")

        val segment = section.segments.single().text!!.segments.single()
        with(segment) {
            assertThat(type).isEqualTo(TextStyleType.PARAGRAPH)
            assertThat(content).isEqualTo(
                "No other Faire retailers within 36 miles have ordered from Sunhouse Ceramics in the past " +
                    "12 months. Other retailers nearby may carry this brand through channels outside Faire.",
            )
        }
    }

    @Test
    fun `measures the same region in kilometres for a viewer outside the United States`() {
        givenViewerCountry(Country.CAN)

        assertThat(noNearbyOrdersContent()).isEqualTo(
            "No other Faire retailers within 59 kilometers have ordered from Sunhouse Ceramics in the past " +
                "12 months. Other retailers nearby may carry this brand through channels outside Faire.",
        )
    }

    @Test
    fun `measures in kilometres when the viewer's country is unknown`() {
        givenViewerCountry(null)

        assertThat(noNearbyOrdersContent()).contains("within 59 kilometers")
    }

    @Test
    fun `rounds the radius down, so the copy never claims more than was searched`() {
        givenDecision(firingDecision(searchRadiusKm = 47.99))

        assertThat(noNearbyOrdersContent()).contains("within 29 miles")
    }

    @Test
    fun `pluralizes the window, so a one-month region does not read as ungrammatical`() {
        givenDecision(firingDecision(stalenessWindowMonths = 1))

        assertThat(noNearbyOrdersContent()).isEqualTo(
            "No other Faire retailers within 36 miles have ordered from Sunhouse Ceramics in the past 1 month. " +
                "Other retailers nearby may carry this brand through channels outside Faire.",
        )
    }

    @Test
    fun `paints the banner in the brand's own colour, so it matches the rest of the brand page`() {
        givenBrandColor("#7D3E1E")

        with(fetcher.getBanner(brandToken)) {
            assertThat(bannerColor).isEqualTo("#7D3E1E")
            assertThat(bannerTextColor).isEqualTo("#FFFFFF")
        }
    }

    @Test
    fun `offers an exclusivity agreement in the modal when the viewer could still claim one`() {
        givenDecision(firingDecision(promoteExclusivity = true))

        val section = exclusivitySection()
        assertThat(section.analyticsIdentifier).isEqualTo("proximityInsightExclusivity")

        val (message, cta) = section.segments
        assertThat(message.text!!.segments.single().content)
            .isEqualTo("You’re also eligible for an exclusivity agreement with Sunhouse Ceramics. ")
        with(cta.cta!!) {
            assertThat(button!!.label).isEqualTo("Learn more")
            assertThat(button!!.variant).isEqualTo(ButtonUIElement.ButtonVariant.PLAIN)
            assertThat(ctaLink).isEqualTo("https://www.faire.com/exclusivity?brandToken=${brandToken.id}")
        }
    }

    @Test
    fun `reads the exclusivity offer and its link as one sentence when segments render adjacent`() {
        givenDecision(firingDecision(promoteExclusivity = true))

        val rendered = exclusivitySection().segments.joinToString(separator = "") { segment ->
            segment.text?.segments?.single()?.content ?: segment.cta!!.button!!.label!!
        }

        assertThat(rendered)
            .isEqualTo("You’re also eligible for an exclusivity agreement with Sunhouse Ceramics. Learn more")
    }

    @Test
    fun `keeps the exclusivity offer after the proximity claim, which is what the banner promised`() {
        givenDecision(firingDecision(promoteExclusivity = true))

        val modal = fetcher.getBanner(brandToken).bannerCtaAction!!.openModalAction!!

        assertThat(modal.contentSections.map { it.analyticsIdentifier })
            .containsExactly("proximityInsightNoNearbyOrders", "proximityInsightExclusivity")
    }

    @Test
    fun `leaves the exclusivity offer out when the viewer cannot claim one`() {
        val modal = fetcher.getBanner(brandToken).bannerCtaAction!!.openModalAction!!

        assertThat(modal.contentSections.single().analyticsIdentifier).isEqualTo("proximityInsightNoNearbyOrders")
    }

    @Test
    fun `falls back to the design's default colours when the brand has no colour of its own`() {
        with(fetcher.getBanner(brandToken)) {
            assertThat(bannerColor).isEqualTo("#F2F1EA")
            assertThat(bannerTextColor).isEqualTo("#333333")
        }
    }

    @Test
    fun `sends no banner when the shared decision suppresses`() {
        givenDecision(
            firingDecision().copy(shouldFire = false, suppressionReason = NEIGHBOUR_FOUND),
        )

        assertThat(fetcher.getBanner(brandToken)).isEqualTo(BrandViewBannerResponse())
    }

    /**
     * A viewer holding an agreement with the brand, and one shut out of it by someone else's, both already have the
     * answer the proximity insight banner would give them. The gate suppresses for each; Layout is the surface that
     * has to honour it.
     */
    @Test
    fun `sends no banner to a viewer whose exclusivity state already settles the question`() {
        for (reason in listOf(WITHIN_EXCLUSIVITY_AGREEMENT, BLOCKED_BY_EXCLUSIVITY_IN_AREA)) {
            givenDecision(firingDecision().copy(shouldFire = false, suppressionReason = reason))

            assertThat(fetcher.getBanner(brandToken)).isEqualTo(BrandViewBannerResponse())
        }
    }

    @Test
    fun `sends no banner when the feature never evaluated a decision`() {
        givenDecision(ProximityInsightDecision.NOT_EVALUATED)

        assertThat(fetcher.getBanner(brandToken)).isEqualTo(BrandViewBannerResponse())
    }

    @Test
    fun `sends no banner to a viewer with no session, and does not consult the decision`() {
        every { sessionDataProvider.get() } returns null

        assertThat(fetcher.getBanner(brandToken)).isEqualTo(BrandViewBannerResponse())
    }

    @Test
    fun `sends no banner when the brand has no name to interpolate`() {
        givenBrand(name = null)

        assertThat(fetcher.getBanner(brandToken)).isEqualTo(BrandViewBannerResponse())
    }

    @Test
    fun `sends no banner for a brand the layout replica has never seen`() {
        every { layoutEntitiesProvider.getLayoutBrandsByToken(setOf(brandToken)) } returns mapOf()

        assertThat(fetcher.getBanner(brandToken)).isEqualTo(BrandViewBannerResponse())
    }

    @Test
    fun `sends no banner when the decision cannot say what it searched`() {
        for (decision in listOf(
            firingDecision(searchRadiusKm = null),
            firingDecision(stalenessWindowMonths = null),
        )) {
            givenDecision(decision)

            assertThat(fetcher.getBanner(brandToken)).isEqualTo(BrandViewBannerResponse())
        }
    }

    @Test
    fun `sends no banner when the region searched is too small to claim any distance`() {
        givenDecision(firingDecision(searchRadiusKm = 1.5))

        assertThat(fetcher.getBanner(brandToken)).isEqualTo(BrandViewBannerResponse())
    }

    @Test
    fun `sends no banner to a viewer in the control arm`() {
        givenBannerArm(shouldShowBanner = false)

        assertThat(fetcher.getBanner(brandToken)).isEqualTo(BrandViewBannerResponse())
    }

    /**
     * The arm is read last, after everything that could leave us with nothing to send. Reading it earlier would
     * enter viewers into the experiment who see the same empty response in either arm.
     */
    @Test
    fun `does not consult the arm when there would be nothing to show anyway`() {
        givenTheArmMustNotBeConsulted()

        givenDecision(ProximityInsightDecision.NOT_EVALUATED)
        assertThat(fetcher.getBanner(brandToken)).isEqualTo(BrandViewBannerResponse())

        givenDecision(firingDecision().copy(shouldFire = false, suppressionReason = NEIGHBOUR_FOUND))
        assertThat(fetcher.getBanner(brandToken)).isEqualTo(BrandViewBannerResponse())

        givenDecision(firingDecision())
        givenBrand(name = null)
        assertThat(fetcher.getBanner(brandToken)).isEqualTo(BrandViewBannerResponse())

        givenBrand()
        givenDecision(firingDecision(searchRadiusKm = 1.5))
        assertThat(fetcher.getBanner(brandToken)).isEqualTo(BrandViewBannerResponse())
    }

    @Test
    fun `records the decision once when it sends a banner`() {
        val decision = firingDecision()
        givenDecision(decision)

        fetcher.getBanner(brandToken)

        assertThat(proximityInsightDecisionRecorder.recorded).containsExactly(recorded(decision))
    }

    @Test
    fun `records the decision once when the decision suppresses the banner`() {
        val decision = firingDecision().copy(shouldFire = false, suppressionReason = NEIGHBOUR_FOUND)
        givenDecision(decision)

        fetcher.getBanner(brandToken)

        assertThat(proximityInsightDecisionRecorder.recorded).containsExactly(recorded(decision))
    }

    @Test
    fun `records the decision once for a viewer in the control arm`() {
        val decision = firingDecision()
        givenDecision(decision)
        givenBannerArm(shouldShowBanner = false)

        fetcher.getBanner(brandToken)

        assertThat(proximityInsightDecisionRecorder.recorded).containsExactly(recorded(decision))
    }

    @Test
    fun `records nothing for a viewer with no session`() {
        every { sessionDataProvider.get() } returns null

        fetcher.getBanner(brandToken)

        assertThat(proximityInsightDecisionRecorder.recorded).isEmpty()
    }

    private fun recorded(decision: ProximityInsightDecision): RecordedProximityInsightDecision {
        return RecordedProximityInsightDecision(brandToken = brandToken, sessionData = sessionData, decision = decision)
    }

    private fun exclusivitySection(): BrandViewBannerResponse.BannerCtaAction.OpenModalAction.ContentSection {
        return fetcher.getBanner(brandToken)
            .bannerCtaAction!!
            .openModalAction!!
            .contentSections
            .last()
    }

    private fun noNearbyOrdersContent(): String? {
        return fetcher.getBanner(brandToken)
            .bannerCtaAction!!
            .openModalAction!!
            .contentSections
            .single()
            .segments
            .single()
            .text!!
            .segments
            .single()
            .content
    }

    private fun givenDecision(decision: ProximityInsightDecision) {
        every { proximityInsightDecisionResolver.resolve(brandToken, sessionData) } returns decision
    }

    private fun givenBannerArm(shouldShowBanner: Boolean) {
        every {
            proximityInsightBannerVisibilityResolver.shouldShowBanner(any(), sessionData)
        } returns shouldShowBanner
    }

    private fun givenTheArmMustNotBeConsulted() {
        every { proximityInsightBannerVisibilityResolver.shouldShowBanner(any(), any()) } throws
            AssertionError("the arm was consulted for a viewer who would have been shown nothing anyway")
    }

    private fun givenBrand(name: String? = BRAND_NAME) {
        val brand = LayoutBrand(token = brandToken.id, name = name)
        every { layoutEntitiesProvider.getLayoutBrandsByToken(setOf(brandToken)) } returns mapOf(brandToken to brand)
    }

    private fun givenBrandColor(hexCode: String?) {
        every { brandStyleColorResolver.getBrandColorOrNull(brandToken) } returns hexCode
    }

    private fun givenViewerCountry(country: Country?) {
        every { proximityInsightViewerProvider.getViewerOrNull() } returns ProximityInsightViewer(
            retailerToken = retailerToken,
            country = country,
            identityConfirmed = true,
            isOnlineOnly = false,
            lastOrderAt = null,
        )
    }

    private fun firingDecision(
        searchRadiusKm: Double? = WIDEST_SEARCH_RADIUS_KM,
        stalenessWindowMonths: Int? = 12,
        promoteExclusivity: Boolean = false,
    ): ProximityInsightDecision {
        return ProximityInsightDecision(
            shouldFire = true,
            evaluated = true,
            suppressionReason = null,
            layers = 31,
            numEligibleNeighbours = 401,
            searchRadiusKm = searchRadiusKm,
            regionCellCount = 2977,
            stalenessWindowMonths = stalenessWindowMonths,
            addressSource = null,
            promoteExclusivity = promoteExclusivity,
        )
    }
}
