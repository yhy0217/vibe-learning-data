package com.faire.catalogs.pricing_parity.mispricing
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueService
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
internal class MsrpMispricingIssueServiceStampReadyForActionsAtTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var service: MsrpMispricingIssueService

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(PENDING_PRICE_LOOKBACK_DAYS, 30L)
    }

    @Test
    fun `stamps unstamped egregious pending rows for the brand`() {
        val token = createRow()

        service.stampReadyForActionsAt(brandToken)

        assertThat(readyForActionsAtOf(token)).isEqualTo(clock.currentDateTime())
    }

    @Test
    fun `does not overwrite an existing stamp`() {
        val existingStamp = clock.currentDateTime().minusDays(5)
        val token = createRow(readyForActionsAt = existingStamp)

        service.stampReadyForActionsAt(brandToken)

        assertThat(readyForActionsAtOf(token)).isEqualTo(existingStamp)
    }

    @Test
    fun `does not stamp rows outside the brand egregious pending lookback window`() {
        val inWindow = createRow()
        val nonEgregious = createRow(isEgregious = false)
        val otherBrand = createRow(brandToken = Token.generate())
        val outsideLookback = createRow(capturedAt = clock.currentDateTime().minusDays(31))
        val rejected = createRow(status = ProductUniverseProductOptionPriceStatus.REJECTED)

        service.stampReadyForActionsAt(brandToken)

        assertThat(readyForActionsAtOf(inWindow)).isEqualTo(clock.currentDateTime())
        assertThat(readyForActionsAtOf(nonEgregious)).isNull()
        assertThat(readyForActionsAtOf(otherBrand)).isNull()
        assertThat(readyForActionsAtOf(outsideLookback)).isNull()
        assertThat(readyForActionsAtOf(rejected)).isNull()
    }

    @Test
    fun `stamps Amazon rows`() {
        val amazon = createRow(source = ProductUniverseProductOptionPriceSource.AMAZON)

        service.stampReadyForActionsAt(brandToken)

        assertThat(readyForActionsAtOf(amazon)).isEqualTo(clock.currentDateTime())
    }

    private fun createRow(
        brandToken: Token<BRAND> = this.brandToken,
        capturedAt: DateTime = clock.currentDateTime().minusDays(1),
        status: ProductUniverseProductOptionPriceStatus = ProductUniverseProductOptionPriceStatus.PENDING,
        isEgregious: Boolean? = true,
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

    private fun readyForActionsAtOf(
        token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    ): DateTime? = transactor.callPrimaryReadOnly { session ->
        ProductUniverseProductOptionPriceQueries.findByToken(session, token).readyForActionsAt
    }
}
