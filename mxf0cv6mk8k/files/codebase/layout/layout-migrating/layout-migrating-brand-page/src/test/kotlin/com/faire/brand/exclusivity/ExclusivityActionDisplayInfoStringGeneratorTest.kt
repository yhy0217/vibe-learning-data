package com.faire.brand.exclusivity

import com.faire.common.Token
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents
import com.faire.localization.NoopDateFormatter
import com.faire.money.MoneyChanger
import com.faire.proto.data.ExclusivityAgreementRequest
import com.faire.proto.data.FaireMoney
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class ExclusivityActionDisplayInfoStringGeneratorTest {
    private val clock = TestClock()
    private val retailerCurrency = CurrencyUnit.CAD

    private val moneyFormatter = mockk<MoneyFormatter> {
        every { format(any(), any(), any()) } answers {
            val money = firstArg<FaireMoney>()
            val cents = if (thirdArg<ShowCents>() == ShowCents.NEVER) "" else ".00"
            "${money.currency}\$${money.amountCents!! / 100}$cents"
        }
    }
    private val moneyChanger = mockk<MoneyChanger> {
        every { convert(any(), retailerCurrency) } answers {
            FaireMoney(amountCents = firstArg<FaireMoney>().amountCents, currency = retailerCurrency.code)
        }
    }
    private val currencyUnitProvider = mockk<ActionScoped<CurrencyUnit>> {
        every { get() } returns retailerCurrency
    }
    private val localeKeyProvider = mockk<ActionScoped<LocaleKey>> {
        every { get() } returns LocaleKey.ENGLISH
    }

    private val generator = ExclusivityActionDisplayInfoStringGenerator(
        stringTranslator = FakeEnglishStringTranslator(),
        moneyFormatter = moneyFormatter,
        moneyChanger = moneyChanger,
        currencyUnitProvider = currencyUnitProvider,
        clock = clock,
        dateFormatter = NoopDateFormatter(),
        localeKeyProvider = localeKeyProvider,
    )

    @Test
    fun `titles a request waiting on the brand as requested`() {
        val state = requestedState(ExclusivityAgreementRequest.State.WAITING_ON_BRAND)

        assertThat(generator.getExclusivityRequestedPromoCardTitle(state)).isEqualTo("Exclusivity request sent")
    }

    @Test
    fun `titles a request waiting on the retailer as a counteroffer`() {
        val state = requestedState(ExclusivityAgreementRequest.State.WAITING_ON_RETAILER)

        assertThat(generator.getExclusivityRequestedPromoCardTitle(state))
            .isEqualTo("Exclusivity: New counteroffer to review")
    }

    @Test
    fun `notes the amount the retailer requested, converted to the retailer's currency, without cents`() {
        val state = requestedState(
            requestState = ExclusivityAgreementRequest.State.WAITING_ON_BRAND,
            retailerRequested = usd(800_00L),
        )

        assertThat(generator.getExclusivityRequestedPromoCardNote(state)).isEqualTo("CAD\$800 requested")
    }

    @Test
    fun `notes the brand's counteroffer in place of the retailer's request when there is one`() {
        val state = requestedState(
            requestState = ExclusivityAgreementRequest.State.WAITING_ON_RETAILER,
            retailerRequested = usd(800_00L),
            brandCounterOffer = usd(1_200_00L),
        )

        assertThat(generator.getExclusivityRequestedPromoCardNote(state)).isEqualTo("CAD\$1200 offer")
    }

    @Test
    fun `notes a counteroffer that has already been answered as a request`() {
        val state = requestedState(
            requestState = ExclusivityAgreementRequest.State.WAITING_ON_BRAND,
            retailerRequested = usd(800_00L),
            brandCounterOffer = usd(1_200_00L),
        )

        assertThat(generator.getExclusivityRequestedPromoCardNote(state)).isEqualTo("CAD\$1200 requested")
    }

    @Test
    fun `titles an unsettled agreement with the balance owed, with cents`() {
        val state = ExclusivityState.Unsettled(
            commitmentBalanceLeftToSpend = usd(25_00L),
            exclusivityAgreementToken = Token.generate<EXCLUSIVITY_AGREEMENT>(),
        )

        assertThat(generator.getUnsettledExclusivityPromoCardTitle(state))
            .isEqualTo("Exclusivity: USD\$25.00 owed on agreement")
    }

    @Test
    fun `titles an active agreement with the balance left to spend and the end date`() {
        val endAt = endsInDays(30)

        assertThat(generator.getActiveExclusivityPromoCardTitle(activeState(usd(100_00L), endAt)))
            .isEqualTo("Exclusivity: USD\$100 left to spend by $endAt")
    }

    @Test
    fun `titles an active agreement whose spend is met with the end date`() {
        val endAt = endsInDays(30)

        assertThat(generator.getActiveExclusivityPromoCardTitle(activeState(usd(0L), endAt)))
            .isEqualTo("Exclusivity active until $endAt")
    }

    @Test
    fun `notes an active agreement whose spend is met and has not yet ended`() {
        assertThat(generator.getActiveExclusivityPromoCardNote(activeState(usd(0L), endsInDays(1))))
            .isEqualTo("Required annual spend met")
    }

    @Test
    fun `does not note an active agreement whose spend is met on the day it ends`() {
        assertThat(generator.getActiveExclusivityPromoCardNote(activeState(usd(0L), clock.currentDateTime()))).isNull()
    }

    @Test
    fun `does not note an active agreement whose spend is met after it has ended`() {
        assertThat(generator.getActiveExclusivityPromoCardNote(activeState(usd(0L), endsInDays(-1)))).isNull()
    }

    @Test
    fun `does not note an active agreement with spend left`() {
        assertThat(generator.getActiveExclusivityPromoCardNote(activeState(usd(100_00L), endsInDays(30)))).isNull()
    }

    private fun usd(amountCents: Long): FaireMoney = FaireMoney(amountCents = amountCents, currency = "USD")

    private fun endsInDays(days: Int): DateTime = clock.currentDateTime().plusDays(days)

    private fun activeState(commitmentBalanceLeftToSpend: FaireMoney, endAt: DateTime): ExclusivityState.Active {
        return ExclusivityState.Active(
            commitmentBalanceLeftToSpend = commitmentBalanceLeftToSpend,
            exclusivityAgreementToken = Token.generate<EXCLUSIVITY_AGREEMENT>(),
            exclusivityAgreementEndAt = endAt,
        )
    }

    private fun requestedState(
        requestState: ExclusivityAgreementRequest.State,
        retailerRequested: FaireMoney = usd(500_00L),
        brandCounterOffer: FaireMoney? = null,
    ): ExclusivityState.Requested {
        return ExclusivityState.Requested(
            state = requestState,
            retailerRequestedCommitmentSpend = retailerRequested,
            brandCounterOfferCommitmentSpend = brandCounterOffer,
        )
    }
}
