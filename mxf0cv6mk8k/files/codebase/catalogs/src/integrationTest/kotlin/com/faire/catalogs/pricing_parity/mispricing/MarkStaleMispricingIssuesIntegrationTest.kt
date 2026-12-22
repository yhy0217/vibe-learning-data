package com.faire.catalogs.pricing_parity.mispricing
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueService
import com.faire.catalogs.pricing_parity.mispricing.task.MarkStaleMispricingIssuesTask
import com.faire.catalogs.settings.PricingResolutionSettings.MISPRICING_ISSUE_STALENESS_ENABLED
import com.faire.catalogs.settings.PricingResolutionSettings.MISPRICING_ISSUE_STALE_MAX_PER_RUN
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MarkStaleMispricingIssuesIntegrationTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var service: MsrpMispricingIssueService

    @Inject
    private lateinit var task: MarkStaleMispricingIssuesTask

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val brandToken = Token.generate<BRAND>()

    private val cutoff: DateTime
        get() = clock.currentDateTime().minusDays(30)

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(PENDING_PRICE_LOOKBACK_DAYS, 30L)
    }

    @Test
    fun `markStaleIssues marks aged-out non-egregious pending rows`() {
        val token = createRow(capturedAt = clock.currentDateTime().minusDays(40))

        val marked = service.markStaleIssues(capturedAtCutoff = cutoff, maxRecords = 100)

        assertThat(marked).isEqualTo(1)
        assertThat(statusOf(token)).isEqualTo(ProductUniverseProductOptionPriceStatus.STALE)
    }

    @Test
    fun `markStaleIssues respects maxRecords and marks the oldest rows first`() {
        val newest = createRow(capturedAt = clock.currentDateTime().minusDays(40))
        val middle = createRow(capturedAt = clock.currentDateTime().minusDays(50))
        val oldest = createRow(capturedAt = clock.currentDateTime().minusDays(60))

        val marked = service.markStaleIssues(capturedAtCutoff = cutoff, maxRecords = 1)

        assertThat(marked).isEqualTo(1)
        assertThat(statusOf(oldest)).isEqualTo(ProductUniverseProductOptionPriceStatus.STALE)
        assertThat(statusOf(middle)).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
        assertThat(statusOf(newest)).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
    }

    @Test
    fun `markStaleIssues is idempotent on rerun`() {
        createRow(capturedAt = clock.currentDateTime().minusDays(40))
        createRow(capturedAt = clock.currentDateTime().minusDays(50))

        assertThat(service.markStaleIssues(capturedAtCutoff = cutoff, maxRecords = 100)).isEqualTo(2)
        assertThat(service.markStaleIssues(capturedAtCutoff = cutoff, maxRecords = 100)).isEqualTo(0)
    }

    @Test
    fun `markStaleIssues leaves egregious rows untouched`() {
        val token = createRow(capturedAt = clock.currentDateTime().minusDays(40), isEgregious = true)

        val marked = service.markStaleIssues(capturedAtCutoff = cutoff, maxRecords = 100)

        assertThat(marked).isEqualTo(0)
        assertThat(statusOf(token)).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
    }

    @Test
    fun `markStaleIssues leaves deadline-stamped rows untouched`() {
        val token = createRow(
            capturedAt = clock.currentDateTime().minusDays(40),
            readyForActionsAt = clock.currentDateTime().minusDays(35),
        )

        val marked = service.markStaleIssues(capturedAtCutoff = cutoff, maxRecords = 100)

        assertThat(marked).isEqualTo(0)
        assertThat(statusOf(token)).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
    }

    @Test
    fun `markStaleIssues leaves rows within the lookback window untouched`() {
        val token = createRow(capturedAt = clock.currentDateTime().minusDays(1))

        val marked = service.markStaleIssues(capturedAtCutoff = cutoff, maxRecords = 100)

        assertThat(marked).isEqualTo(0)
        assertThat(statusOf(token)).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
    }

    @Test
    fun `markStaleIssues leaves already-resolved rows untouched`() {
        val token = createRow(
            capturedAt = clock.currentDateTime().minusDays(40),
            status = ProductUniverseProductOptionPriceStatus.RESOLVED,
        )

        val marked = service.markStaleIssues(capturedAtCutoff = cutoff, maxRecords = 100)

        assertThat(marked).isEqualTo(0)
        assertThat(statusOf(token)).isEqualTo(ProductUniverseProductOptionPriceStatus.RESOLVED)
    }

    @Test
    fun `task no-ops when the kill switch is off`() {
        settingsMutator.writeSingleValue(MISPRICING_ISSUE_STALENESS_ENABLED, false)
        val token = createRow(capturedAt = clock.currentDateTime().minusDays(40))

        task.doWork()

        assertThat(statusOf(token)).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
    }

    @Test
    fun `task marks aged-out rows when enabled`() {
        settingsMutator.writeSingleValue(MISPRICING_ISSUE_STALENESS_ENABLED, true)
        settingsMutator.writeSingleValue(MISPRICING_ISSUE_STALE_MAX_PER_RUN, 2000L)
        val token = createRow(capturedAt = clock.currentDateTime().minusDays(40))

        task.doWork()

        assertThat(statusOf(token)).isEqualTo(ProductUniverseProductOptionPriceStatus.STALE)
    }

    private fun createRow(
        capturedAt: DateTime,
        status: ProductUniverseProductOptionPriceStatus = ProductUniverseProductOptionPriceStatus.PENDING,
        isEgregious: Boolean? = false,
        readyForActionsAt: DateTime? = null,
        source: ProductUniverseProductOptionPriceSource = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
    ): Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE> = transactor.callPrimary { session ->
        priceFactory.create(
            session = session,
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            productToken = Token.generate<PRODUCT>(),
            brandToken = brandToken,
            referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
            source = source,
            pageOptionToken = null,
            canonicalCrawlToken = null,
            capturedAt = capturedAt,
            status = status,
            isEgregious = isEgregious,
            readyForActionsAt = readyForActionsAt,
        ).token
    }

    private fun statusOf(
        token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    ): ProductUniverseProductOptionPriceStatus = transactor.callPrimary { session ->
        ProductUniverseProductOptionPriceQueries.findByToken(session, token).status
    }
}
