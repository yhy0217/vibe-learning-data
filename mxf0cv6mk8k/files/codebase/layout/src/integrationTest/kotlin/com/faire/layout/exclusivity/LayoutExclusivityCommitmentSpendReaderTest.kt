package com.faire.layout.exclusivity

import com.faire.address.FaireEncodedH3Index
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.ExclusivityAgreementQueries
import com.faire.money.MoneyChanger
import com.faire.orders.events.brand_orders.BrandOrderCurrencyConversionRateEvent
import com.faire.persistence.QuerySource
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandOrder.ConversionRate.Event.CREATED
import com.faire.proto.data.CurrencyConversionRate
import com.faire.proto.data.ExclusivityAgreement
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val GEO_INDEX = FaireEncodedH3Index("8f2830828052d25")
private val MINIMUM_SPEND = moneyOf(200_00L, USD)

@MiskTest(startService = true)
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class LayoutExclusivityCommitmentSpendReaderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var moneyChanger: MoneyChanger

    @Inject
    private lateinit var reader: LayoutExclusivityCommitmentSpendReader

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `sums same-currency orders net of their brand-funded order-level discounts`() {
        val agreementToken = seedAgreement()
        createOrder(itemsTotalMinor = 120_00L, brandFundedDiscountsMinor = 20_00L)
        createOrder(itemsTotalMinor = 50_00L, brandFundedDiscountsMinor = 5_00L)

        assertThat(readCommitmentSpend(agreementToken)).isEqualTo(
            LayoutExclusivityCommitmentSpend(
                commitmentSpent = moneyOf(145_00L, USD),
                commitmentRemaining = moneyOf(55_00L, USD),
            ),
        )
    }

    @Test
    fun `converts a cross-currency order with its stored rate and reports in the retailer's currency`() {
        val agreementToken = seedAgreement(retailerCurrency = EUR)
        createOrder(
            itemsTotalMinor = 50_00L,
            retailerCurrency = EUR,
            currencyConversionRates = listOf(createdRate(from = USD, to = EUR, rate = 0.5)),
        )

        assertThat(readCommitmentSpend(agreementToken)).isEqualTo(
            LayoutExclusivityCommitmentSpend(
                commitmentSpent = moneyChanger.convert(moneyOf(100_00L, USD), EUR),
                commitmentRemaining = moneyChanger.convert(moneyOf(100_00L, USD), EUR),
            ),
        )
    }

    @Test
    fun `dates a split order by its original's creation`() {
        val agreementToken = seedAgreement()
        val now = clock.currentDateTime()
        val originalBeforeWindow = createOrder(
            itemsTotalMinor = 0L,
            state = BrandOrder.State.CANCELED,
            createdAt = now.minusDays(40),
        )
        val originalInWindow = createOrder(
            itemsTotalMinor = 0L,
            state = BrandOrder.State.CANCELED,
            createdAt = now.minusDays(20),
        )
        createOrder(itemsTotalMinor = 70_00L, originalBrandOrderToken = originalBeforeWindow)
        createOrder(itemsTotalMinor = 40_00L, originalBrandOrderToken = originalInWindow)

        assertThat(readCommitmentSpend(agreementToken)?.commitmentSpent).isEqualTo(moneyOf(40_00L, USD))
    }

    @Test
    fun `excludes canceled orders and orders outside the agreement window but keeps orders awaiting review`() {
        val agreementToken = seedAgreement()
        createOrder(itemsTotalMinor = 30_00L, state = BrandOrder.State.CANCELED)
        createOrder(itemsTotalMinor = 25_00L, createdAt = clock.currentDateTime().minusDays(40))
        createOrder(itemsTotalMinor = 10_00L, state = BrandOrder.State.WAITING_ON_REVIEW)

        assertThat(readCommitmentSpend(agreementToken)?.commitmentSpent).isEqualTo(moneyOf(10_00L, USD))
    }

    @Test
    fun `the brand counts only the orders it has accepted`() {
        val agreementToken = seedAgreement()
        createOrder(itemsTotalMinor = 30_00L, state = BrandOrder.State.CANCELED)
        createOrder(itemsTotalMinor = 10_00L, state = BrandOrder.State.WAITING_ON_REVIEW)
        createOrder(itemsTotalMinor = 15_00L, state = BrandOrder.State.NEW)
        createOrder(itemsTotalMinor = 20_00L, state = BrandOrder.State.WAITING_ON_RELEASE)
        createOrder(itemsTotalMinor = 40_00L)

        assertThat(readCommitmentSpend(agreementToken, QuerySource.BRAND)).isEqualTo(
            LayoutExclusivityCommitmentSpend(
                commitmentSpent = moneyOf(40_00L, USD),
                commitmentRemaining = moneyOf(160_00L, USD),
            ),
        )
    }

    @Test
    fun `the brand sees the spend in its own currency`() {
        val agreementToken = seedAgreement(retailerCurrency = EUR)
        createOrder(
            itemsTotalMinor = 50_00L,
            retailerCurrency = EUR,
            currencyConversionRates = listOf(createdRate(from = USD, to = EUR, rate = 0.5)),
        )

        with(readCommitmentSpend(agreementToken, QuerySource.BRAND)!!) {
            assertThat(commitmentSpent.amountCents).isEqualTo(100_00L)
            assertThat(commitmentSpent.currency).isEqualTo(USD.code)
            assertThat(commitmentRemaining).isEqualTo(moneyOf(100_00L, USD))
        }
    }

    @Test
    fun `counts an order placed in the courtesy period before a first agreement starts`() {
        val now = clock.currentDateTime()
        val agreementToken = seedAgreement(startAt = now)
        createOrder(itemsTotalMinor = 10_00L, createdAt = now.minusHours(1))

        assertThat(readCommitmentSpend(agreementToken)?.commitmentSpent).isEqualTo(moneyOf(10_00L, USD))
    }

    @Test
    fun `is unknown when an order in the window has not been backfilled`() {
        val agreementToken = seedAgreement()
        createOrder(itemsTotalMinor = 10_00L)
        createOrder(itemsTotalMinor = null)

        assertThat(readCommitmentSpend(agreementToken)).isNull()
    }

    @Test
    fun `is unknown when an order's brand-funded discounts have not been backfilled`() {
        val agreementToken = seedAgreement()
        createOrder(itemsTotalMinor = 10_00L)
        createOrder(itemsTotalMinor = 10_00L, brandFundedDiscountsMinor = null)

        assertThat(readCommitmentSpend(agreementToken)).isNull()
    }

    @Test
    fun `excludes an order placed in the courtesy period before a renewal agreement starts`() {
        val now = clock.currentDateTime()
        val agreementToken = seedAgreement(
            startAt = now,
            previousAgreementToken = Token.generate(),
        )
        createOrder(itemsTotalMinor = 10_00L, createdAt = now.minusHours(1))
        createOrder(itemsTotalMinor = 25_00L, createdAt = now.plusHours(1))

        assertThat(readCommitmentSpend(agreementToken)?.commitmentSpent).isEqualTo(moneyOf(25_00L, USD))
    }

    @Test
    fun `excludes an order placed after a concluded agreement's concludedAt`() {
        val now = clock.currentDateTime()
        val agreementToken = seedAgreement(
            startAt = now.minusDays(60),
            endAt = now.plusDays(30),
            concludedAt = now.minusDays(10),
        )
        createOrder(itemsTotalMinor = 40_00L, createdAt = now.minusDays(20))
        createOrder(itemsTotalMinor = 30_00L, createdAt = now.minusDays(5))

        assertThat(readCommitmentSpend(agreementToken)?.commitmentSpent).isEqualTo(moneyOf(40_00L, USD))
    }

    @Test
    fun `clamps remaining spend to zero when orders exceed the agreement minimum`() {
        val agreementToken = seedAgreement()
        createOrder(itemsTotalMinor = 250_00L)

        assertThat(readCommitmentSpend(agreementToken)).isEqualTo(
            LayoutExclusivityCommitmentSpend(
                commitmentSpent = moneyOf(250_00L, USD),
                commitmentRemaining = moneyOf(0L, USD),
            ),
        )
    }

    @Test
    fun `includes a split order created after the agreement ends when its original was placed in the window`() {
        val now = clock.currentDateTime()
        val agreementToken = seedAgreement(startAt = now.minusDays(60), endAt = now.minusDays(10))
        val originalInWindow = createOrder(
            itemsTotalMinor = 0L,
            state = BrandOrder.State.CANCELED,
            createdAt = now.minusDays(20),
        )
        createOrder(
            itemsTotalMinor = 65_00L,
            createdAt = now.minusDays(2),
            originalBrandOrderToken = originalInWindow,
        )

        assertThat(readCommitmentSpend(agreementToken)?.commitmentSpent).isEqualTo(moneyOf(65_00L, USD))
    }

    @Test
    fun `is unknown when an order's retailer currency has not been backfilled`() {
        val agreementToken = seedAgreement()
        createOrder(itemsTotalMinor = 10_00L, retailerCurrency = null)

        assertThat(readCommitmentSpend(agreementToken)).isNull()
    }

    private fun seedAgreement(
        retailerCurrency: CurrencyUnit = USD,
        startAt: DateTime = clock.currentDateTime().minusDays(30),
        endAt: DateTime = startAt.plusYears(1),
        previousAgreementToken: Token<EXCLUSIVITY_AGREEMENT>? = null,
        concludedAt: DateTime? = null,
    ): Token<EXCLUSIVITY_AGREEMENT> {
        testSetupHelper.createBrand(token = brandToken, shopCurrency = USD)
        testSetupHelper.createRetailer(token = retailerToken, currencyUnit = retailerCurrency)
        return testSetupHelper.createExclusivityAgreement(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = ExclusivityAgreement.State.ACTIVE,
            startAt = startAt,
            endAt = endAt,
            applicableGeoIndex = GEO_INDEX,
            minimumSpend = MINIMUM_SPEND,
            previousAgreementToken = previousAgreementToken,
            concludedAt = concludedAt,
        ).token
    }

    private fun createOrder(
        itemsTotalMinor: Long?,
        state: BrandOrder.State = BrandOrder.State.PROCESSING,
        createdAt: DateTime = clock.currentDateTime(),
        retailerCurrency: CurrencyUnit? = USD,
        brandFundedDiscountsMinor: Long? = 0L,
        originalBrandOrderToken: Token<BRAND_ORDER>? = null,
        currencyConversionRates: List<BrandOrderCurrencyConversionRateEvent> = listOf(),
    ): Token<BRAND_ORDER> {
        return testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = state,
            createdAt = createdAt,
            retailerItemsTotalAfterItemLevelDiscountMinor = itemsTotalMinor,
            retailerBrandFundedOrderLevelDiscountsMinor = brandFundedDiscountsMinor,
            retailerCurrency = retailerCurrency,
            originalBrandOrderToken = originalBrandOrderToken,
            currencyConversionRates = currencyConversionRates,
        ).token
    }

    private fun createdRate(from: CurrencyUnit, to: CurrencyUnit, rate: Double): BrandOrderCurrencyConversionRateEvent {
        return BrandOrderCurrencyConversionRateEvent(
            version = 0L,
            event = CREATED,
            currencyConversionRate = CurrencyConversionRate(
                fromCurrency = from.code,
                toCurrency = to.code,
                rate = rate,
            ),
            createdAt = clock.currentDateTime(),
            updatedAt = clock.currentDateTime(),
        )
    }

    private fun readCommitmentSpend(agreementToken: Token<EXCLUSIVITY_AGREEMENT>): LayoutExclusivityCommitmentSpend? {
        return transactor.callReplicaReadOnly { session ->
            reader.getRetailerCommitmentSpend(
                session = session,
                agreement = ExclusivityAgreementSummary(
                    ExclusivityAgreementQueries.findByToken(session, agreementToken),
                ),
            )
        }
    }

    private fun readCommitmentSpend(
        agreementToken: Token<EXCLUSIVITY_AGREEMENT>,
        querySource: QuerySource,
    ): LayoutExclusivityCommitmentSpend? {
        return transactor.callReplicaReadOnly { session ->
            reader.getCommitmentSpend(
                session = session,
                agreement = ExclusivityAgreementSummary(
                    ExclusivityAgreementQueries.findByToken(session, agreementToken),
                ),
                querySource = querySource,
            )
        }
    }
}
