package com.faire.catalogs.pricing_parity.mispricing

import com.faire.api.isBadRequest
import com.faire.catalogs.CatalogsComponentTestModule
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.NoopImageUpdater
import com.faire.catalogs.persistence.pricing_parity.CatalogsPricingParityPersistenceModule
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedback
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssue
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssuesStatsService
import com.faire.catalogs.proto.GetMispricingIssuesStatsRequest
import com.faire.catalogs.proto.GetMispricingIssuesStatsResponse
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.TokenType.USER
import com.faire.core.cache.NoOpWireCacheUpdater
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCacheLocaleSpecificUpdater
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.images.ImageUpdater
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.Transactor
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.product.pricing.ListMispricingIssuesFilters.IssueType
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

private const val RESOLUTION_DEADLINE_DAYS = 10L
private const val LOOKBACK_DAYS = 30L
private val US_MARKET = GeoConstraint(country = ISO3166Alpha3.USA)
private val EU_MARKET = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION)

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MispricingIssuesStatsServiceMarketScopeTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(CatalogsComponentTestModule)
            install(NoopStringTranslatorModule)
            install(CatalogsSchemaValidatorModule)
            install(LocalizableStringReadModule)
            install(CatalogsProductsPersistenceModule)
            install(CatalogsPricingParityPersistenceModule)
            bind<WireAdapter>().to<UncachedWireAdapter>()
            bind<WireCacheLocaleSpecificUpdater>().to<NoOpWireCacheUpdater>()
            bind<ImageUpdater>().toInstance(NoopImageUpdater)
        }
    }

    @Inject
    private lateinit var statsService: MispricingIssuesStatsService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var feedbackFactory: DbCatalogMispricingResolutionFeedback.Factory

    @Inject
    private lateinit var feedbackIssueFactory: DbCatalogMispricingResolutionFeedbackIssue.Factory

    @Inject
    private lateinit var appealFactory: DbCatalogMsrpViolationAppeal.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(EGREGIOUS_RESOLUTION_DEADLINE_DAYS, RESOLUTION_DEADLINE_DAYS)
        settingsMutator.writeSingleValue(PENDING_PRICE_LOOKBACK_DAYS, LOOKBACK_DAYS)
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
    }

    @Test
    fun `without a market every count covers every currency`() {
        createEditorStatusIssues(CurrencyUnit.USD)
        createEditorStatusIssues(CurrencyUnit.EUR)
        transitionIssue(createIssue(CurrencyUnit.USD), ProductUniverseProductOptionPriceStatus.RESOLVED)

        val response = getStats(geoConstraint = null)

        with(response) {
            assertThat(pendingIssuesCount).isEqualTo(4L)
            assertThat(egregiousIssuesCount).isEqualTo(2L)
            assertThat(egregiousProductCount).isEqualTo(2L)
            assertThat(nonEgregiousIssuesCount).isEqualTo(2L)
            assertThat(reviewRequiredIssuesCount).isEqualTo(2L)
            assertThat(appealUnderReviewIssuesCount).isEqualTo(2L)
            assertThat(requiredProductCount).isNull()
            assertThat(latestResolvedAt).isNull()
        }
    }

    @Test
    fun `a country scopes every count to that market's currency`() {
        createEditorStatusIssues(CurrencyUnit.USD)
        createEditorStatusIssues(CurrencyUnit.EUR)

        val response = getStats(GeoConstraint(country = ISO3166Alpha3.USA))

        with(response) {
            assertThat(pendingIssuesCount).isEqualTo(2L)
            assertThat(egregiousIssuesCount).isEqualTo(1L)
            assertThat(egregiousProductCount).isEqualTo(1L)
            assertThat(nonEgregiousIssuesCount).isEqualTo(1L)
            assertThat(reviewRequiredIssuesCount).isEqualTo(1L)
            assertThat(appealUnderReviewIssuesCount).isEqualTo(1L)
            assertThat(requiredProductCount).isEqualTo(1L)
            assertThat(atRiskProductCount).isEqualTo(1L)
            assertThat(inReviewProductCount).isEqualTo(1L)
            assertThat(declinedProductCount).isEqualTo(1L)
            assertThat(resolvedProductCount).isEqualTo(1L)
            assertThat(latestResolvedAt).isNull()
        }
    }

    @Test
    fun `a country group scopes the editor status counts to that market's currency`() {
        createEditorStatusIssues(CurrencyUnit.USD)
        createEditorStatusIssues(CurrencyUnit.EUR)
        createIssue(CurrencyUnit.EUR, ProductUniverseProductOptionPriceStatus.RESOLVED)

        val response = getStats(GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION))

        with(response) {
            assertThat(requiredProductCount).isEqualTo(1L)
            assertThat(atRiskProductCount).isEqualTo(1L)
            assertThat(inReviewProductCount).isEqualTo(1L)
            assertThat(declinedProductCount).isEqualTo(1L)
            assertThat(resolvedProductCount).isEqualTo(2L)
        }
    }

    @Test
    fun `the resolution due date comes from the market's own egregious issues`() {
        val now = clock.currentDateTime()
        createIssue(CurrencyUnit.USD, isEgregious = true, readyForActionsAt = now.minusDays(2))
        createIssue(CurrencyUnit.EUR, isEgregious = true, readyForActionsAt = now.minusDays(5))

        val allMarkets = getStats(geoConstraint = null)
        val usaOnly = getStats(GeoConstraint(country = ISO3166Alpha3.USA))

        assertThat(allMarkets.egregiousResolutionDueAt).isEqualTo(now.plusDays(5).millis)
        assertThat(usaOnly.egregiousResolutionDueAt).isEqualTo(now.plusDays(8).millis)
    }

    @Test
    fun `downranked counts stay brand-wide while past-deadline counts follow the market`() {
        val pastDeadline = clock.currentDateTime().minusDays(RESOLUTION_DEADLINE_DAYS.toInt() + 1)
        createIssue(CurrencyUnit.USD, isEgregious = true, readyForActionsAt = pastDeadline)
        createIssue(CurrencyUnit.EUR, isEgregious = true, readyForActionsAt = pastDeadline)
        createIssue(CurrencyUnit.EUR, isEgregious = true, readyForActionsAt = pastDeadline)
        val sharedProduct = Token.generate<PRODUCT>()
        val sharedOption = Token.generate<PRODUCT_OPTION>()
        val usdIssue = createIssue(CurrencyUnit.USD, productToken = sharedProduct, productOptionToken = sharedOption)
        val usdResolvedAt = clock.currentDateTime()
        transitionIssue(usdIssue, ProductUniverseProductOptionPriceStatus.RESOLVED)
        clock.advance(Duration.ofDays(1))
        val eurIssue = createIssue(CurrencyUnit.EUR, productToken = sharedProduct, productOptionToken = sharedOption)
        val eurResolvedAt = clock.currentDateTime()
        transitionIssue(eurIssue, ProductUniverseProductOptionPriceStatus.RESOLVED)

        val allMarkets = getStats(geoConstraint = null)
        val usOnly = getStats(US_MARKET)
        val euOnly = getStats(EU_MARKET)

        with(allMarkets) {
            assertThat(downrankedProductCount).isEqualTo(3L)
            assertThat(downrankedOptionCount).isEqualTo(3L)
        }
        with(usOnly) {
            assertThat(resolvedProductCount).isEqualTo(1L)
            assertThat(latestResolvedAt).isEqualTo(usdResolvedAt.millis)
            assertThat(downrankedProductCount).isEqualTo(3L)
            assertThat(downrankedOptionCount).isEqualTo(3L)
        }
        with(euOnly) {
            assertThat(resolvedProductCount).isEqualTo(1L)
            assertThat(latestResolvedAt).isEqualTo(eurResolvedAt.millis)
            assertThat(downrankedProductCount).isEqualTo(3L)
            assertThat(downrankedOptionCount).isEqualTo(3L)
            assertThat(egregiousPostDeadlineProductCount).isEqualTo(2L)
            assertThat(egregiousPostDeadlineOptionCount).isEqualTo(2L)
        }
    }

    @Test
    fun `resolved options count once per product and undated products still count`() {
        val product = Token.generate<PRODUCT>()
        val firstOption = createIssue(CurrencyUnit.USD, productToken = product)
        transitionIssue(firstOption, ProductUniverseProductOptionPriceStatus.RESOLVED)
        clock.advance(Duration.ofDays(1))
        val secondOptionResolvedAt = clock.currentTimeMillis()
        val secondOption = createIssue(CurrencyUnit.USD, productToken = product)
        transitionIssue(secondOption, ProductUniverseProductOptionPriceStatus.RESOLVED)
        clock.advance(Duration.ofDays(1))
        createIssue(CurrencyUnit.USD, ProductUniverseProductOptionPriceStatus.RESOLVED)

        with(getStats(US_MARKET)) {
            assertThat(resolvedProductCount).isEqualTo(2L)
            assertThat(latestResolvedAt).isEqualTo(secondOptionResolvedAt)
        }
    }

    @Test
    fun `a reopened issue uses its second resolution time`() {
        val issue = createIssue(CurrencyUnit.USD, isEgregious = true)
        transitionIssue(issue, ProductUniverseProductOptionPriceStatus.RESOLVED)
        clock.advance(Duration.ofDays(1))
        transitionIssue(issue, ProductUniverseProductOptionPriceStatus.PENDING)

        with(getStats(US_MARKET)) {
            assertThat(resolvedProductCount).isEqualTo(0L)
            assertThat(latestResolvedAt).isNull()
        }

        clock.advance(Duration.ofDays(1))
        transitionIssue(issue, ProductUniverseProductOptionPriceStatus.RESOLVED)

        with(getStats(US_MARKET)) {
            assertThat(resolvedProductCount).isEqualTo(1L)
            assertThat(latestResolvedAt).isEqualTo(clock.currentTimeMillis())
        }
    }

    @Test
    fun `a resolved row that loses option selection cannot advance the timestamp`() {
        val product = Token.generate<PRODUCT>()
        val option = Token.generate<PRODUCT_OPTION>()
        createIssue(CurrencyUnit.USD, isEgregious = true, productToken = product, productOptionToken = option)
        clock.advance(Duration.ofDays(1))
        val resolvedIssue = createIssue(CurrencyUnit.USD, productToken = product, productOptionToken = option)
        transitionIssue(resolvedIssue, ProductUniverseProductOptionPriceStatus.RESOLVED)

        with(getStats(US_MARKET)) {
            assertThat(requiredProductCount).isEqualTo(1L)
            assertThat(resolvedProductCount).isEqualTo(0L)
            assertThat(latestResolvedAt).isNull()
        }
    }

    @Test
    fun `old captures can contribute a resolution time only when eligible as egregious`() {
        val oldCapture = clock.currentDateTime().minusDays(LOOKBACK_DAYS.toInt() + 1)
        val egregiousIssue = createIssue(CurrencyUnit.USD, isEgregious = true, capturedAt = oldCapture)
        val egregiousResolvedAt = clock.currentDateTime()
        transitionIssue(egregiousIssue, ProductUniverseProductOptionPriceStatus.RESOLVED)
        clock.advance(Duration.ofDays(1))
        val nonEgregiousIssue = createIssue(CurrencyUnit.USD, isEgregious = false, capturedAt = oldCapture)
        transitionIssue(nonEgregiousIssue, ProductUniverseProductOptionPriceStatus.RESOLVED)

        with(getStats(US_MARKET)) {
            assertThat(resolvedProductCount).isEqualTo(1L)
            assertThat(latestResolvedAt).isEqualTo(egregiousResolvedAt.millis)
        }

        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, false)

        with(getStats(US_MARKET)) {
            assertThat(resolvedProductCount).isEqualTo(0L)
            assertThat(latestResolvedAt).isNull()
        }
    }

    @Test
    fun `a market with no issues in its currency returns zero counts`() {
        createEditorStatusIssues(CurrencyUnit.USD)

        val response = getStats(GeoConstraint(country = ISO3166Alpha3.GBR))

        with(response) {
            assertThat(pendingIssuesCount).isEqualTo(0L)
            assertThat(requiredProductCount).isEqualTo(0L)
            assertThat(resolvedProductCount).isEqualTo(0L)
            assertThat(latestResolvedAt).isNull()
        }
    }

    @Test
    fun `rejects a market that is not a pricing market`() {
        assertThatThrownBy {
            getStats(GeoConstraint(country = ISO3166Alpha3.JPN))
        }.isBadRequest("country or countryGroup is not a pricing market.")
    }

    @Test
    fun `counts distinct pending products linked to a rejected appeal in the requested market`() {
        val product = Token.generate<PRODUCT>()
        val usdIssue = createIssue(
            CurrencyUnit.USD,
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            isEgregious = true,
            productToken = product,
        )
        val secondUsdOption = createIssue(CurrencyUnit.USD, isEgregious = true, productToken = product)
        val eurIssue = createIssue(CurrencyUnit.EUR, isEgregious = true)
        val nonEgregious = createIssue(CurrencyUnit.USD, isEgregious = false)
        createAppeal(CatalogMsrpAppealDecision.REJECTED, usdIssue, secondUsdOption, eurIssue, nonEgregious)
        transitionIssue(usdIssue, ProductUniverseProductOptionPriceStatus.PENDING)
        createIssue(CurrencyUnit.USD, isEgregious = true)

        assertThat(getStats(US_MARKET).appealDeniedProductCount).isEqualTo(1L)
        assertThat(getStats(EU_MARKET).appealDeniedProductCount).isEqualTo(1L)
        assertThat(getStats(geoConstraint = null, issueType = null).appealDeniedProductCount).isEqualTo(2L)
        assertThat(getStats(US_MARKET, IssueType.UNDERPRICED).appealDeniedProductCount).isEqualTo(0L)
    }

    @Test
    fun `a pending appeal supersedes a same-second denial only for its linked issues`() {
        val reappealedIssue = createIssue(CurrencyUnit.USD, isEgregious = true)
        val stillDeniedIssue = createIssue(CurrencyUnit.EUR, isEgregious = true)
        createAppeal(CatalogMsrpAppealDecision.REJECTED, reappealedIssue, stillDeniedIssue)
        createAppeal(null, reappealedIssue)

        assertThat(getStats(US_MARKET).appealDeniedProductCount).isEqualTo(0L)
        assertThat(getStats(EU_MARKET).appealDeniedProductCount).isEqualTo(1L)
    }

    @Test
    fun `a newer approved appeal suppresses an older denial`() {
        val issue = createIssue(CurrencyUnit.USD, isEgregious = true)
        createAppeal(CatalogMsrpAppealDecision.REJECTED, issue)
        clock.advance(Duration.ofSeconds(1))
        createAppeal(CatalogMsrpAppealDecision.APPROVED, issue)

        assertThat(getStats(US_MARKET).appealDeniedProductCount).isEqualTo(0L)
    }

    @Test
    fun `does not count a denial when same-second decisions disagree`() {
        val issue = createIssue(CurrencyUnit.USD, isEgregious = true)
        createAppeal(CatalogMsrpAppealDecision.APPROVED, issue)
        createAppeal(CatalogMsrpAppealDecision.REJECTED, issue)

        assertThat(getStats(US_MARKET).appealDeniedProductCount).isEqualTo(0L)
    }

    @Test
    fun `a reopened issue counts only after a new denial`() {
        val issue = createIssue(CurrencyUnit.USD, isEgregious = true)
        createAppeal(CatalogMsrpAppealDecision.REJECTED, issue)
        transitionIssue(issue, ProductUniverseProductOptionPriceStatus.RESOLVED)
        clock.advance(Duration.ofSeconds(1))
        transitionIssue(issue, ProductUniverseProductOptionPriceStatus.PENDING)

        assertThat(getStats(US_MARKET).appealDeniedProductCount).isEqualTo(0L)

        clock.advance(Duration.ofSeconds(1))
        createAppeal(CatalogMsrpAppealDecision.REJECTED, issue)

        assertThat(getStats(US_MARKET).appealDeniedProductCount).isEqualTo(1L)
    }

    @Test
    fun `does not count a denial when submission and reopening share a timestamp`() {
        val issue = createIssue(CurrencyUnit.USD, isEgregious = true)
        transitionIssue(issue, ProductUniverseProductOptionPriceStatus.RESOLVED)
        clock.advance(Duration.ofSeconds(1))
        transitionIssue(issue, ProductUniverseProductOptionPriceStatus.PENDING)
        createAppeal(CatalogMsrpAppealDecision.REJECTED, issue)

        assertThat(getStats(US_MARKET).appealDeniedProductCount).isEqualTo(0L)
    }

    @Test
    fun `does not count fixed issues, upheld issues, or another brand's denied issues`() {
        val fixedIssue = createIssue(CurrencyUnit.USD, isEgregious = true)
        val upheldIssue = createIssue(
            CurrencyUnit.USD,
            status = ProductUniverseProductOptionPriceStatus.REJECTED,
            isEgregious = true,
        )
        createAppeal(CatalogMsrpAppealDecision.REJECTED, fixedIssue, upheldIssue)
        transitionIssue(fixedIssue, ProductUniverseProductOptionPriceStatus.RESOLVED)
        createIssue(CurrencyUnit.USD, isEgregious = true)
        val otherBrand = Token.generate<BRAND>()
        val otherBrandIssue = createIssue(CurrencyUnit.USD, isEgregious = true, owner = otherBrand)
        createAppeal(CatalogMsrpAppealDecision.REJECTED, otherBrandIssue, owner = otherBrand)

        assertThat(getStats(US_MARKET).appealDeniedProductCount).isEqualTo(0L)
    }

    private fun createAppeal(
        decision: CatalogMsrpAppealDecision?,
        vararg issues: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        owner: Token<BRAND> = brandToken,
    ) {
        val userToken = Token.generate<USER>()
        transactor.callPrimary { session ->
            val feedback = feedbackFactory.create(session, owner, userToken)
            for (issue in issues) {
                feedbackIssueFactory.create(session, feedback.token, issue)
            }
            val appeal = appealFactory.create(session, owner, feedback.token)
            if (decision != null) {
                appeal.setDecision(session, decision, userToken, adminComment = null, decidedAt = clock.currentDateTime())
            }
        }
    }

    private fun getStats(
        geoConstraint: GeoConstraint?,
        issueType: IssueType? = IssueType.OVERPRICED,
    ): GetMispricingIssuesStatsResponse =
        statsService.getMispricingIssuesStats(
            GetMispricingIssuesStatsRequest(
                brandToken = brandToken.id,
                issueType = issueType,
                geoConstraint = geoConstraint,
            ),
        )

    private fun createEditorStatusIssues(currency: CurrencyUnit) {
        createIssue(currency, ProductUniverseProductOptionPriceStatus.PENDING, isEgregious = true)
        createIssue(currency, ProductUniverseProductOptionPriceStatus.PENDING, isEgregious = false)
        createIssue(currency, ProductUniverseProductOptionPriceStatus.APPEALED)
        createIssue(currency, ProductUniverseProductOptionPriceStatus.REJECTED)
        createIssue(currency, ProductUniverseProductOptionPriceStatus.RESOLVED)
        createIssue(currency, ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED)
    }

    private fun createIssue(
        currency: CurrencyUnit,
        status: ProductUniverseProductOptionPriceStatus = ProductUniverseProductOptionPriceStatus.PENDING,
        isEgregious: Boolean? = null,
        readyForActionsAt: DateTime? = null,
        productToken: Token<PRODUCT> = Token.generate(),
        productOptionToken: Token<PRODUCT_OPTION> = Token.generate(),
        capturedAt: DateTime = clock.currentDateTime(),
        owner: Token<BRAND> = brandToken,
    ): Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE> {
        return transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = owner,
                referenceMsrp = FaireMoney(amountCents = 2999L, currency = currency.code),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = capturedAt,
                status = status,
                isEgregious = isEgregious,
                readyForActionsAt = readyForActionsAt,
            ).token
        }
    }

    private fun transitionIssue(
        issueToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        status: ProductUniverseProductOptionPriceStatus,
    ) {
        transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, issueToken)
                .transitionStatus(session, status, clock)
        }
    }
}
