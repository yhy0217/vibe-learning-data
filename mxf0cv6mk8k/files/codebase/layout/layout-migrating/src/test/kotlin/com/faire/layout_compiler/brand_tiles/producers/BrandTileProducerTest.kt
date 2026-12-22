package com.faire.layout_compiler.brand_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.env.ConfigVars
import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.time.Clock
import com.faire.enrichment.products.BrandPromoLabelFetcher
import com.faire.enrichment.products.producers.FaireFundedPromoAndEuropeanLocalDiscount
import com.faire.enrichment.products.producers.FormattedBrandReviewRatingProducer.BrandReviewRating
import com.faire.layout.BrandTileFactory
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.product_tiles.ProductTileSetting.PRODUCT_AND_BRAND_TILE_PROGRAM_TAGS_261027
import com.faire.product_tiles.ProductTileSetting.TURN_ON_BRAND_TAGS_261106
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandTile
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingReason
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InsiderLabel
import com.faire.proto.data.MarketListButtonState
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Sizing
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.slate.foundations.Color
import com.faire.proto.tiles.presentation.BrandTileTag
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder.Companion.InsiderBenefitsWithLabel
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_PALETTE_SWAP_XP_261202
import com.faire.settings.FulfilledByFaireSetting.ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private val NOW = DateTime(2026, 1, 15, 12, 0, 0, DateTimeZone.UTC)

@TagProductArea(ProductArea.BRAND_TILE)
@ExtendWith(TestMetricsExtension::class)
internal class BrandTileProducerTest {
    private val brandTileFactory = mockk<BrandTileFactory>()
    private val configVars = mockk<ConfigVars>()
    private val brandPromoLabelFetcher = mockk<BrandPromoLabelFetcher>()
    private val clock = mockk<Clock>()
    private val settings = mockk<Settings>()
    private val producer = BrandTileProducer(
        brandTileFactory = brandTileFactory,
        clock = clock,
        brandPromoLabelFetcher = brandPromoLabelFetcher,
        brandPromoCollectionFetcher = mockk(),
        stringTranslator = mockk(),
        configVars = configVars,
        settings = settings,
    )

    private val loggedOutSessionData = mockk<SessionData>()
    private val retailerSessionData = mockk<RetailerSessionData>()

    @BeforeEach
    fun setup() {
        Logger.setInstances(FakeEnv(Env.TEST), Clock(), null, setOf(TestWarningAppender.getFactory()), null)
        every { clock.currentDateTime() } returns NOW
        every { configVars.getDouble(BrandTileConfigKey.FILTERED_OUT_BRAND_PERCENTAGE_THRESHOLD_DEFAULT) } returns 60.0
        every { configVars.getDouble(BrandTileConfigKey.FILTERED_OUT_BRAND_PERCENTAGE_THRESHOLD_SEARCH_SURFACES) } returns 1.0
        every { brandPromoLabelFetcher.getPromoLabels(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns mapOf()
        every { loggedOutSessionData.retailerToken } returns null
        every { settings.get(retailerSessionData, INSIDER_PALETTE_SWAP_XP_261202) } returns false
    }

    @AfterEach
    fun tearDown() {
        TestWarningAppender.reset()
    }

    @Test
    fun `records zero percent when no brands are filtered out`() {
        val brandToken = Token.generate<BRAND>()
        val brandTile = BrandTile(token = brandToken.id)
        every { brandTileFactory.createBrandTiles(any(), any()) } returns listOf(
            mockk { every { this@mockk.brandTile } returns brandTile },
        )

        produces(brandTokens = setOf(brandToken), brands = listOf(LayoutBrand(token = brandToken.id, name = "Test Brand")))

        assertThatMetric(BrandTileProducerMetric)
            .withLabels(BrandTileProducerMetric.Labels.DISPLAY_PAGE withValue ComponentDisplayPage.DISCOVER_PAGE)
            .hasSumValueOf(0.0)
        assertThat(TestWarningAppender.takeLastMessageContaining("brands were filtered out")).isNull()
    }

    @Test
    fun `records metric when brands are filtered out`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val brandTile = BrandTile(token = brandToken1.id)
        every { brandTileFactory.createBrandTiles(any(), any()) } returns listOf(
            mockk { every { this@mockk.brandTile } returns brandTile },
        )

        produces(
            brandTokens = setOf(brandToken1, brandToken2),
            brands = listOf(LayoutBrand(token = brandToken1.id, name = "Brand 1"), LayoutBrand(token = brandToken2.id, name = "Brand 2")),
        )

        assertThatMetric(BrandTileProducerMetric)
            .withLabels(BrandTileProducerMetric.Labels.DISPLAY_PAGE withValue ComponentDisplayPage.DISCOVER_PAGE)
            .hasSumValueOf(50.0)
        assertThat(TestWarningAppender.takeLastMessageContaining("brands were filtered out")).isNull()
    }

    @Test
    fun `logs warning when filtered out percentage exceeds default threshold`() {
        val brandTokens = (1..4).mapToSet { Token.generate<BRAND>() }
        val brandTile = BrandTile(token = brandTokens.first().id)
        every { brandTileFactory.createBrandTiles(any(), any()) } returns listOf(
            mockk { every { this@mockk.brandTile } returns brandTile },
        )

        produces(
            brandTokens = brandTokens,
            brands = brandTokens.map { LayoutBrand(token = it.id, name = "Test Brand") },
            displayPage = ComponentDisplayPage.DISCOVER_PAGE,
        )

        assertThatMetric(BrandTileProducerMetric)
            .withLabels(BrandTileProducerMetric.Labels.DISPLAY_PAGE withValue ComponentDisplayPage.DISCOVER_PAGE)
            .hasSumValueOf(75.0)

        val warningLog = TestWarningAppender.takeLastEntryContaining { it.message.contains("brands were filtered out") }
        assertThat(warningLog).isNotNull()
        assertThat(warningLog!!.message).isEqualTo("More than 60.0% of brands were filtered out")
        assertThat(warningLog.metadata[CustomLogDetails.key("originalCount")]).isEqualTo(4)
        assertThat(warningLog.metadata[CustomLogDetails.key("filteredCount")]).isEqualTo(1)
        assertThat(warningLog.metadata[CustomLogDetails.key("filteredOutCount")]).isEqualTo(3)
        assertThat(warningLog.metadata[CustomLogDetails.key("filteredOutPercentage")]).isEqualTo(75.0)
        assertThat(warningLog.metadata[CustomLogDetails.key("displayPage")]).isEqualTo("DISCOVER_PAGE")
    }

    @Test
    fun `does not report negative percentage when brands list produces tiles outside brandTokens`() {
        // `brands` is a separately-produced input and can contain brand tokens beyond the
        // `brandTokens` target set (e.g. brands referenced elsewhere on the page); the resulting
        // tile map can therefore be larger than `brandTokens` without that meaning nothing was filtered out.
        val brandToken = Token.generate<BRAND>()
        val extraBrandToken1 = Token.generate<BRAND>()
        val extraBrandToken2 = Token.generate<BRAND>()
        every { brandTileFactory.createBrandTiles(any(), any()) } returns listOf(brandToken, extraBrandToken1, extraBrandToken2).map { token ->
            mockk { every { this@mockk.brandTile } returns BrandTile(token = token.id) }
        }

        produces(
            brandTokens = setOf(brandToken),
            brands = listOf(
                LayoutBrand(token = brandToken.id, name = "Brand"),
                LayoutBrand(token = extraBrandToken1.id, name = "Extra Brand 1"),
                LayoutBrand(token = extraBrandToken2.id, name = "Extra Brand 2"),
            ),
        )

        assertThatMetric(BrandTileProducerMetric)
            .withLabels(BrandTileProducerMetric.Labels.DISPLAY_PAGE withValue ComponentDisplayPage.DISCOVER_PAGE)
            .hasSumValueOf(0.0)
    }

    @Test
    fun `logs warning when filtered out percentage exceeds search threshold`() {
        val brandTokens = (1..4).mapToSet { Token.generate<BRAND>() }
        val brandTile = BrandTile(token = brandTokens.first().id)
        every { brandTileFactory.createBrandTiles(any(), any()) } returns listOf(
            mockk { every { this@mockk.brandTile } returns brandTile },
        )

        produces(
            brandTokens = brandTokens,
            brands = brandTokens.map { LayoutBrand(token = it.id, name = "Test Brand") },
            displayPage = ComponentDisplayPage.SEARCH_PAGE,
        )

        assertThatMetric(BrandTileProducerMetric)
            .withLabels(BrandTileProducerMetric.Labels.DISPLAY_PAGE withValue ComponentDisplayPage.SEARCH_PAGE)
            .hasSumValueOf(75.0)

        val warningLog = TestWarningAppender.takeLastEntryContaining { it.message.contains("brands were filtered out") }
        assertThat(warningLog).isNotNull()
        assertThat(warningLog!!.message).isEqualTo("More than 1.0% of brands were filtered out")
        assertThat(warningLog.metadata[CustomLogDetails.key("displayPage")]).isEqualTo("SEARCH_PAGE")
    }

    @Test
    fun `hasNewProducts is true only when the last product was added within the past 30 days`() {
        val within = NOW.minusDays(29).millis
        val onBoundary = NOW.minusDays(30).millis
        val outside = NOW.minusDays(31).millis

        assertThat(hasNewProductsFor(lastProductAddedAt = within)).isTrue()
        assertThat(hasNewProductsFor(lastProductAddedAt = onBoundary)).isFalse()
        assertThat(hasNewProductsFor(lastProductAddedAt = outside)).isFalse()
        assertThat(hasNewProductsFor(lastProductAddedAt = null)).isFalse()
    }

    @Test
    fun `isFollowing is true for followed brands and null otherwise`() {
        val followedToken = Token.generate<BRAND>()
        val unfollowedToken = Token.generate<BRAND>()
        stubBrandTilesFor(followedToken, unfollowedToken)

        val result = produces(
            brandTokens = setOf(followedToken, unfollowedToken),
            brands = listOf(layoutBrand(followedToken), layoutBrand(unfollowedToken)),
            followedBrands = setOf(followedToken),
        )

        assertThat(result.getValue(followedToken).isFollowing).isTrue()
        assertThat(result.getValue(unfollowedToken).isFollowing).isNull()
    }

    @Test
    fun `avgBrandReviewRating is set for brands with a formatted rating and null otherwise`() {
        val ratedToken = Token.generate<BRAND>()
        val unratedToken = Token.generate<BRAND>()
        stubBrandTilesFor(ratedToken, unratedToken)

        val result = produces(
            brandTokens = setOf(ratedToken, unratedToken),
            brands = listOf(layoutBrand(ratedToken), layoutBrand(unratedToken)),
            averageBrandRatingByBrandToken = mapOf(ratedToken to BrandReviewRating("4.0")),
        )

        assertThat(result.getValue(ratedToken).avgBrandReviewRating).isEqualTo("4.0")
        assertThat(result.getValue(unratedToken).avgBrandReviewRating).isNull()
    }

    @Test
    fun `isHighlightedBrandForPromotionalEvent is true only for promotional brands`() {
        val promotionalToken = Token.generate<BRAND>()
        val nonPromotionalToken = Token.generate<BRAND>()
        stubBrandTilesFor(promotionalToken, nonPromotionalToken)

        val result = produces(
            brandTokens = setOf(promotionalToken, nonPromotionalToken),
            brands = listOf(layoutBrand(promotionalToken), layoutBrand(nonPromotionalToken)),
            promotionalBrands = setOf(promotionalToken),
        )

        assertThat(result.getValue(promotionalToken).isHighlightedBrandForPromotionalEvent).isTrue()
        assertThat(result.getValue(nonPromotionalToken).isHighlightedBrandForPromotionalEvent).isFalse()
    }

    @Test
    fun `tags match product tile tags when in treatment and brand tags are on`() {
        stubProgramTagsSettings(isInTreatment = true, isBrandTagsOn = true)

        assertThat(produceTileWithAllProgramLabels().tags).containsExactly(
            BrandTileTag(
                body = "Free shipping",
                backgroundColor = ServerColor(slateColor = Color.PROGRAM_SURFACE_INSIDER_PRIMARY),
                contentColor = ServerColor(slateColor = Color.PROGRAM_TEXT_INSIDER),
                icon = FaireIcon(
                    type = FaireIcon.Type.INSIDER_KEY,
                    colorToken = ColorTokenKey.DECORATIVE_ICON_60,
                    iconSize = Sizing.SIZING_XS,
                ),
            ),
            BrandTileTag(
                body = "15% off",
                borderColor = ServerColor(slateColor = Color.BORDER_MUTED),
                contentColor = ServerColor(slateColor = Color.MESSAGE_TEXT_SALE),
            ),
            BrandTileTag(
                body = "Faire Source",
                backgroundColor = ServerColor(slateColor = Color.PROGRAM_SURFACE_FAIRE_SOURCE_PRIMARY),
                contentColor = ServerColor(slateColor = Color.PROGRAM_TEXT_FAIRE_SOURCE),
            ),
        )
    }

    @Test
    fun `tags are empty in control`() {
        stubProgramTagsSettings(isInTreatment = false, isBrandTagsOn = true)

        assertThat(produceTileWithAllProgramLabels().tags).isEmpty()
    }

    @Test
    fun `tags are empty in treatment when brand tags are off`() {
        stubProgramTagsSettings(isInTreatment = true, isBrandTagsOn = false)

        assertThat(produceTileWithAllProgramLabels().tags).isEmpty()
    }

    @Test
    fun `tags are empty when logged out`() {
        assertThat(produceTileWithAllProgramLabels(sessionData = loggedOutSessionData).tags).isEmpty()
    }

    @Test
    fun `brand promo tag has no icon for brands highlighted for the promotional event`() {
        stubProgramTagsSettings(isInTreatment = true, isBrandTagsOn = true)
        val highlightedToken = Token.generate<BRAND>()
        stubBrandTilesFor(highlightedToken)
        stubBrandTilePromoLabels(highlightedToken)

        val result = produces(
            brandTokens = setOf(highlightedToken),
            brands = listOf(layoutBrand(highlightedToken)),
            promotionalBrands = setOf(highlightedToken),
            sessionData = retailerSessionData,
        )

        assertThat(result.getValue(highlightedToken).tags.single().icon).isNull()
    }

    @Test
    fun `assigns the program tags experiment in control when brand tags are on and the tile shows a program label`() {
        stubProgramTagsSettings(isInTreatment = false, isBrandTagsOn = true)

        assertThat(produceTileWithAllProgramLabels().settingsToAssignOnView)
            .containsExactly(PRODUCT_AND_BRAND_TILE_PROGRAM_TAGS_261027.name)
    }

    @Test
    fun `assigns the program tags experiment in treatment when brand tags are on and the tile shows a program label`() {
        stubProgramTagsSettings(isInTreatment = true, isBrandTagsOn = true)

        assertThat(produceTileWithAllProgramLabels().settingsToAssignOnView)
            .containsExactly(PRODUCT_AND_BRAND_TILE_PROGRAM_TAGS_261027.name)
    }

    @Test
    fun `assigns the program tags experiment when brand tags are on and the tile shows a minimum and a rating`() {
        stubProgramTagsSettings(isInTreatment = false, isBrandTagsOn = true)
        val brandToken = Token.generate<BRAND>()
        stubBrandTilesFor(brandToken)

        val result = produces(
            brandTokens = setOf(brandToken),
            brands = listOf(layoutBrand(brandToken)),
            minimumOrderAmountByBrandToken = mapOf(brandToken to FaireMoney(amountCents = 100_00L, currency = "USD")),
            averageBrandRatingByBrandToken = mapOf(brandToken to BrandReviewRating("4.8")),
            sessionData = retailerSessionData,
        )

        assertThat(result.getValue(brandToken).settingsToAssignOnView)
            .containsExactly(PRODUCT_AND_BRAND_TILE_PROGRAM_TAGS_261027.name)
    }

    @Test
    fun `assigns the shared minimum experiment on a Faire Source brand even when its label is hidden`() {
        stubProgramTagsSettings(isInTreatment = false, isBrandTagsOn = false)
        val brandToken = Token.generate<BRAND>()
        stubBrandTilesFor(brandToken)

        val result = produces(
            brandTokens = setOf(brandToken),
            brands = listOf(layoutBrand(brandToken)),
            unfilteredFaireSourceLabelsByBrandToken = mapOf(brandToken to InformationMessage(text = "Faire Source")),
            sessionData = retailerSessionData,
        )

        assertThat(result.getValue(brandToken).faireSourceLabel).isNull()
        assertThat(result.getValue(brandToken).settingsToAssignOnView)
            .containsExactly(ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112.name)
    }

    @Test
    fun `assigns nothing when brand tags are off`() {
        stubProgramTagsSettings(isInTreatment = true, isBrandTagsOn = false)

        assertThat(produceTileWithAllProgramLabels().settingsToAssignOnView).isEmpty()
    }

    @Test
    fun `uses swapped Insider tag colors when palette swap is enabled`() {
        stubProgramTagsSettings(isInTreatment = true, isBrandTagsOn = true)
        every { settings.get(retailerSessionData, INSIDER_PALETTE_SWAP_XP_261202) } returns true

        val tile = produceTileWithAllProgramLabels()

        val insiderTag = tile.tags.first { it.body == "Free shipping" }
        assertThat(insiderTag.backgroundColor).isEqualTo(ServerColor(slateColor = Color.PROGRAM_SURFACE_INSIDER_PRIMARY))
        assertThat(insiderTag.contentColor).isEqualTo(ServerColor(slateColor = Color.TEXT_PRIMARY))
        assertThat(insiderTag.icon?.colorToken).isEqualTo(ColorTokenKey.CORE_ICON_PRIMARY)
    }

    @Test
    fun `keeps control Insider tag colors when palette swap is disabled`() {
        stubProgramTagsSettings(isInTreatment = true, isBrandTagsOn = true)

        val tile = produceTileWithAllProgramLabels()

        val insiderTag = tile.tags.first { it.body == "Free shipping" }
        assertThat(insiderTag.backgroundColor).isEqualTo(ServerColor(slateColor = Color.PROGRAM_SURFACE_INSIDER_PRIMARY))
        assertThat(insiderTag.contentColor).isEqualTo(ServerColor(slateColor = Color.PROGRAM_TEXT_INSIDER))
        assertThat(insiderTag.icon?.colorToken).isEqualTo(ColorTokenKey.DECORATIVE_ICON_60)
        assertThat(tile.settingsToAssignOnView).containsExactly(PRODUCT_AND_BRAND_TILE_PROGRAM_TAGS_261027.name)
    }

    private fun stubProgramTagsSettings(isInTreatment: Boolean, isBrandTagsOn: Boolean) {
        every { settings.get(retailerSessionData, PRODUCT_AND_BRAND_TILE_PROGRAM_TAGS_261027) } returns isInTreatment
        every { settings.get(retailerSessionData, TURN_ON_BRAND_TAGS_261106) } returns isBrandTagsOn
    }

    private fun produceTileWithAllProgramLabels(sessionData: SessionData = retailerSessionData): BrandTile {
        val brandToken = Token.generate<BRAND>()
        stubBrandTilesFor(brandToken)
        stubBrandTilePromoLabels(brandToken)

        return produces(
            brandTokens = setOf(brandToken),
            brands = listOf(layoutBrand(brandToken)),
            insiderBenefitsWithLabelsByBrandToken = mapOf(
                brandToken to InsiderBenefitsWithLabel(
                    insiderBenefits = ApplicableMembershipBenefits(benefits = listOf(INSIDER_FREE_SHIPPING)),
                    insiderLabel = InsiderLabel(text = "Free shipping"),
                    displayedThreshold = null,
                ),
            ),
            faireSourceLabelsByBrandToken = mapOf(brandToken to InformationMessage(text = "Faire Source")),
            sessionData = sessionData,
        ).getValue(brandToken)
    }

    private fun stubBrandTilePromoLabels(vararg brandTokens: Token<BRAND>) {
        every {
            brandPromoLabelFetcher.getPromoLabels(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns brandTokens.associateWith {
            BrandPromoLabelFetcher.PromoLabels(
                regularPromoLabel = null,
                preorderPromoLabel = null,
                mixedPreorderPromoLabel = null,
                brandTilePromoLabel = "15% off",
            )
        }
    }

    private fun hasNewProductsFor(lastProductAddedAt: Long?): Boolean {
        val brandToken = Token.generate<BRAND>()
        stubBrandTilesFor(brandToken)

        return produces(
            brandTokens = setOf(brandToken),
            brands = listOf(layoutBrand(brandToken, lastProductAddedAt = lastProductAddedAt)),
        ).getValue(brandToken).hasNewProducts!!
    }

    private fun layoutBrand(brandToken: Token<BRAND>, lastProductAddedAt: Long? = null): LayoutBrand {
        return LayoutBrand(
            token = brandToken.id,
            name = "Test Brand",
            lastProductAddedAt = lastProductAddedAt,
        )
    }

    private fun stubBrandTilesFor(vararg brandTokens: Token<BRAND>) {
        every { brandTileFactory.createBrandTiles(any(), any()) } returns brandTokens.map { brandToken ->
            mockk { every { this@mockk.brandTile } returns BrandTile(token = brandToken.id) }
        }
    }

    private fun produces(
        brandTokens: Set<Token<BRAND>>,
        brands: List<LayoutBrand>,
        displayPage: ComponentDisplayPage = ComponentDisplayPage.DISCOVER_PAGE,
        followedBrands: Set<Token<BRAND>> = setOf(),
        minimumOrderAmountByBrandToken: Map<Token<BRAND>, FaireMoney?> = mapOf(),
        averageBrandRatingByBrandToken: Map<Token<BRAND>, BrandReviewRating> = mapOf(),
        promotionalBrands: Set<Token<BRAND>> = setOf(),
        insiderBenefitsWithLabelsByBrandToken: Map<Token<BRAND>, InsiderBenefitsWithLabel> = mapOf(),
        faireSourceLabelsByBrandToken: Map<Token<BRAND>, InformationMessage> = mapOf(),
        unfilteredFaireSourceLabelsByBrandToken: Map<Token<BRAND>, InformationMessage> = mapOf(),
        sessionData: SessionData = loggedOutSessionData,
    ): Map<Token<BRAND>, BrandTile> = producer.produces(
        brandTokens = brandTokens,
        brands = brands,
        insiderBenefitsWithLabelsByBrandToken = insiderBenefitsWithLabelsByBrandToken,
        minimumOrderAmountByBrandToken = minimumOrderAmountByBrandToken,
        averageBrandRatingByBrandToken = averageBrandRatingByBrandToken,
        followedBrands = followedBrands,
        brandsOnMarketList = mapOf<Token<BRAND>, MarketListButtonState>(),
        catalogPromotionsByBrandToken = mapOf<Token<BRAND>, List<BrandPromoCollection>>(),
        brandPromoRetailer = null,
        faireFundedPromosAndEuropeanLocalDiscounts = mapOf<Token<BRAND>, FaireFundedPromoAndEuropeanLocalDiscount>(),
        promotionalBrands = promotionalBrands,
        faireSourceLabelsByBrandToken = faireSourceLabelsByBrandToken,
        unfilteredFaireSourceLabelsByBrandToken = unfilteredFaireSourceLabelsByBrandToken,
        containerStyle = BrandTile.ContainerStyle.DEFAULT,
        freeShippingReasonsByBrand = mapOf<Token<BRAND>, FreeShippingReason>(),
        retailer = null,
        includeProductPromoFallback = false,
        displayPage = displayPage,
        sessionData = sessionData,
    )
}
