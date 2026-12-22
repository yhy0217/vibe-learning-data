package com.faire.brand.banner

import com.faire.brand.seams.BrandPageBrandSpecificCreditBalanceFetcher
import com.faire.brand.seams.BrandPageRemainingCreditBalance
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.MoneyFormatter
import com.faire.orders.brand_orders.CoreBrandOrderSetting.FAIRE_CREDIT_DETAILS_ENABLED_SYNC_251030
import com.faire.orders.brand_orders.CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_251021
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandSpecificCredit.BrandSpecificCreditType
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.PromoDisplayText
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val USD = "USD"
private const val BRAND_NAME = "Test Brand"

private const val FORMATTED_TOTAL = "$30.00"
private const val FORMATTED_EXCLUSIVITY_AMOUNT = "$20.00"
private const val FORMATTED_VOLUME_PRICING_AMOUNT = "$10.00"

private const val FORMATTED_EARLIER_DATE = "Jan 31, 2026"
private const val FORMATTED_LATER_DATE = "Feb 28, 2026"

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class BrandViewBannerBrandSpecificFaireCreditsPromoProducerTest {
    private val settings: Settings = mockk()
    private val brandSpecificCreditBalanceFetcher: BrandPageBrandSpecificCreditBalanceFetcher = mockk()
    private val moneyFormatter: MoneyFormatter = mockk()
    private val dateFormatter: DateFormatter = mockk()

    private val producer = BrandViewBannerBrandSpecificFaireCreditsPromoProducer(
        dateFormatter = dateFormatter,
        stringTranslator = FakeEnglishStringTranslator(),
        settings = settings,
        brandSpecificCreditBalanceFetcher = brandSpecificCreditBalanceFetcher,
        moneyFormatter = moneyFormatter,
    )

    private val brandToken = Token.generate<BRAND>()
    private val retailerSessionData = FakeRetailerSessionData(Token.generate<RETAILER>())
    private val brand = Brand(token = brandToken.id, name = BRAND_NAME)

    // Dates are anchored in UTC because Long.toDateTime() (used by the producer) resolves in UTC.
    private val earlierExpiration = DateTime(2026, 1, 31, 0, 0, DateTimeZone.UTC)
    private val laterExpiration = DateTime(2026, 2, 28, 0, 0, DateTimeZone.UTC)

    @BeforeEach
    fun setUp() {
        // Default: both gating settings enabled. Individual tests override as needed.
        every { settings.get(retailerSessionData, VOLUME_PRICING_DISABLED_251021) } returns true
        every { settings.get(retailerSessionData, FAIRE_CREDIT_DETAILS_ENABLED_SYNC_251030) } returns true
    }

    @Test
    fun `returns null when session is not a retailer session`() {
        assertThat(producer.produce(brand = brand, sessionData = FakeLoggedOutSessionData)).isNull()
    }

    @Test
    fun `returns null when volume pricing disabled setting is off`() {
        every { settings.get(retailerSessionData, VOLUME_PRICING_DISABLED_251021) } returns false

        assertThat(producer.produce(brand = brand, sessionData = retailerSessionData)).isNull()
    }

    @Test
    fun `returns null when faire credit details setting is off`() {
        every { settings.get(retailerSessionData, FAIRE_CREDIT_DETAILS_ENABLED_SYNC_251030) } returns false

        assertThat(producer.produce(brand = brand, sessionData = retailerSessionData)).isNull()
    }

    @Test
    fun `returns null when there are no credit balances`() {
        stubBalances(listOf())

        assertThat(producer.produce(brand = brand, sessionData = retailerSessionData)).isNull()
    }

    @Test
    fun `returns null when total credit balance is zero`() {
        stubBalances(
            listOf(
                remainingCreditBalance(
                    amountCents = 0,
                    expiration = laterExpiration,
                    creditType = BrandSpecificCreditType.EXCLUSIVITY,
                ),
            ),
        )

        assertThat(producer.produce(brand = brand, sessionData = retailerSessionData)).isNull()
    }

    @Test
    fun `returns faire credit promo with credit details sorted by expiration descending`() {
        // Provided in ascending expiration order to assert the producer re-sorts descending.
        stubBalances(
            listOf(
                remainingCreditBalance(
                    amountCents = 2000,
                    expiration = earlierExpiration,
                    creditType = BrandSpecificCreditType.EXCLUSIVITY,
                ),
                remainingCreditBalance(
                    amountCents = 1000,
                    expiration = laterExpiration,
                    creditType = BrandSpecificCreditType.VOLUME_PRICING,
                ),
            ),
        )

        every {
            moneyFormatter.format(moneyOf(3000, USD), showCurrencySymbol = true)
        } returns FORMATTED_TOTAL
        every {
            moneyFormatter.format(moneyOf(2000, USD), showCurrencySymbol = true)
        } returns FORMATTED_EXCLUSIVITY_AMOUNT
        every {
            moneyFormatter.format(moneyOf(1000, USD), showCurrencySymbol = true)
        } returns FORMATTED_VOLUME_PRICING_AMOUNT
        every {
            dateFormatter.format(earlierExpiration, FaireDateFormat.SHORT_DATE_WITH_YEAR)
        } returns FORMATTED_EARLIER_DATE
        every {
            dateFormatter.format(laterExpiration, FaireDateFormat.SHORT_DATE_WITH_YEAR)
        } returns FORMATTED_LATER_DATE

        val result = producer.produce(brand = brand, sessionData = retailerSessionData)!!

        assertThat(result.type).isEqualTo(PromoDisplayText.PromoType.FAIRE_CREDIT)
        assertThat(result.title).isEqualTo("Faire credits: $FORMATTED_TOTAL")

        val faireCreditMetadata = result.toPromoDisplayText()
            .ctaNavigationAction!!
            .deferredToClientAction!!
            .faireCreditMetadata!!
        assertThat(faireCreditMetadata.title).isEqualTo("Faire credits with $BRAND_NAME")
        assertThat(faireCreditMetadata.description)
            .isEqualTo("Automatically applied at checkout when you place an order.")

        // Sorted by expiration descending: the volume pricing credit (later expiry) precedes exclusivity.
        assertThat(faireCreditMetadata.creditDetails.map { it.creditTitle })
            .containsExactly(
                "Volume pricing credit: $FORMATTED_VOLUME_PRICING_AMOUNT",
                "Exclusivity credit: $FORMATTED_EXCLUSIVITY_AMOUNT",
            )
        assertThat(faireCreditMetadata.creditDetails.map { it.creditDescription })
            .containsExactly(
                "Expires: $FORMATTED_LATER_DATE",
                "Expires: $FORMATTED_EARLIER_DATE",
            )
    }

    @Test
    fun `excludes non-positive balances from credit details`() {
        stubBalances(
            listOf(
                remainingCreditBalance(
                    amountCents = 3000,
                    expiration = laterExpiration,
                    creditType = BrandSpecificCreditType.EXCLUSIVITY,
                ),
                remainingCreditBalance(
                    amountCents = 0,
                    expiration = earlierExpiration,
                    creditType = BrandSpecificCreditType.VOLUME_PRICING,
                ),
            ),
        )

        // The total (3000) and the only positive line item (3000) share the same money value.
        every {
            moneyFormatter.format(moneyOf(3000, USD), showCurrencySymbol = true)
        } returns FORMATTED_EXCLUSIVITY_AMOUNT
        every {
            dateFormatter.format(laterExpiration, FaireDateFormat.SHORT_DATE_WITH_YEAR)
        } returns FORMATTED_LATER_DATE

        val result = producer.produce(brand = brand, sessionData = retailerSessionData)!!

        val faireCreditMetadata = result.toPromoDisplayText()
            .ctaNavigationAction!!
            .deferredToClientAction!!
            .faireCreditMetadata!!
        assertThat(faireCreditMetadata.creditDetails.map { it.creditTitle })
            .containsExactly("Exclusivity credit: $FORMATTED_EXCLUSIVITY_AMOUNT")
    }

    private fun stubBalances(balances: List<BrandPageRemainingCreditBalance>) {
        every {
            brandSpecificCreditBalanceFetcher.getNonExpiredCreditBalances(
                retailerToken = retailerSessionData.retailerToken,
                brandToken = brandToken,
                type = null,
            )
        } returns balances
    }

    private fun remainingCreditBalance(
        amountCents: Long,
        expiration: DateTime,
        creditType: BrandSpecificCreditType,
    ): BrandPageRemainingCreditBalance {
        return BrandPageRemainingCreditBalance(
            creditToken = null,
            remainingCreditBalance = FaireMoney(amountCents = amountCents, currency = USD),
            remainingCreditExpirationDate = expiration.millis,
            creditType = creditType,
        )
    }
}
