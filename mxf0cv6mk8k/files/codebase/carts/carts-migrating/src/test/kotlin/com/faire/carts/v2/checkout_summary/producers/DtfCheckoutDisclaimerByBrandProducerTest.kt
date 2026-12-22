package com.faire.carts.v2.checkout_summary.producers

import com.faire.address.Country
import com.faire.carts.dtf_disclaimers.CartDtfDisclaimerGenerator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandOrder.FreeDutiesReason
import com.faire.proto.data.BrandOrder.FreeDutiesReason.INSIDER_FREE_DUTIES
import com.faire.proto.data.CartItem
import com.faire.proto.data.Disclaimer
import com.faire.proto.data.Retailer
import com.faire.proto.data.TaxDetail
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.DUTIES)
internal class DtfCheckoutDisclaimerByBrandProducerTest {
    private val cartDtfDisclaimerGenerator = mockk<CartDtfDisclaimerGenerator>()

    private val producer = DtfCheckoutDisclaimerByBrandProducer(
        cartDtfDisclaimerGenerator = cartDtfDisclaimerGenerator,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val retailer = Retailer(token = retailerToken.id, country = Country.AUS.iso3166alpha3.name)
    private val brandToken = Token.generate<BRAND>()
    private val otherBrandToken = Token.generate<BRAND>()
    private val brand = Brand(
        token = brandToken.id,
        basedIn = Country.GBR.name,
        shipsFrom = Country.GBR.name,
    )
    private val otherBrand = Brand(
        token = otherBrandToken.id,
        basedIn = Country.AUS.name,
        shipsFrom = Country.AUS.name,
    )
    private val brandCart = brandCart(brandToken, itemCount = 1)
    private val otherBrandCart = brandCart(otherBrandToken, itemCount = 1)

    @Test
    fun `produce returns the generated checkout disclaimer for each brand that has one`() {
        val estimatedDutiesAndTaxes = listOf(TaxDetail(taxType = "DUTY"))
        val dtfDisclaimer = Disclaimer(message = "Import fees billed separately by carrier")
        every {
            cartDtfDisclaimerGenerator.getCheckoutDisclaimer(
                retailerToken = retailerToken,
                freeDutiesReason = INSIDER_FREE_DUTIES,
                sourceCountry = Country.GBR,
                retailerCountry = Country.AUS,
                estimatedDutiesAndTaxes = estimatedDutiesAndTaxes,
                currency = CurrencyUnit.USD,
                ddpWhitelisted = true,
                isMultiBrandCheckout = true,
            )
        } returns dtfDisclaimer
        every {
            cartDtfDisclaimerGenerator.getCheckoutDisclaimer(
                retailerToken = retailerToken,
                freeDutiesReason = null,
                sourceCountry = Country.AUS,
                retailerCountry = Country.AUS,
                estimatedDutiesAndTaxes = listOf(),
                currency = CurrencyUnit.USD,
                ddpWhitelisted = null,
                isMultiBrandCheckout = true,
            )
        } returns null

        val result = produce(
            estimatedDutiesAndTaxesForBrand = mapOf(brandToken to estimatedDutiesAndTaxes),
            freeDutiesReasonByBrand = mapOf(brandToken to INSIDER_FREE_DUTIES),
            ddpWhitelistedByBrandToken = mapOf(brandToken to true),
        )

        assertThat(result).isEqualTo(mapOf(brandToken to dtfDisclaimer))
    }

    @Test
    fun `brand carts without items do not make the checkout multi-brand`() {
        val dtfDisclaimer = Disclaimer(message = "Import fees billed separately by carrier")
        every {
            cartDtfDisclaimerGenerator.getCheckoutDisclaimer(
                retailerToken = retailerToken,
                freeDutiesReason = null,
                sourceCountry = Country.GBR,
                retailerCountry = Country.AUS,
                estimatedDutiesAndTaxes = listOf(),
                currency = CurrencyUnit.USD,
                ddpWhitelisted = null,
                isMultiBrandCheckout = false,
            )
        } returns dtfDisclaimer
        every {
            cartDtfDisclaimerGenerator.getCheckoutDisclaimer(
                retailerToken = retailerToken,
                freeDutiesReason = null,
                sourceCountry = Country.AUS,
                retailerCountry = Country.AUS,
                estimatedDutiesAndTaxes = listOf(),
                currency = CurrencyUnit.USD,
                ddpWhitelisted = null,
                isMultiBrandCheckout = false,
            )
        } returns null

        val result = produce(brandCarts = listOf(brandCart, brandCart(otherBrandToken, itemCount = 0)))

        assertThat(result).isEqualTo(mapOf(brandToken to dtfDisclaimer))
    }

    @Test
    fun `produce returns no disclaimers when the destination country is unknown`() {
        val result = produce(destinationCountry = null)

        assertThat(result).isEmpty()
    }

    private fun produce(
        brandCarts: List<BrandCart> = listOf(brandCart, otherBrandCart),
        destinationCountry: Country? = Country.AUS,
        estimatedDutiesAndTaxesForBrand: Map<Token<BRAND>, List<TaxDetail>?> = mapOf(),
        freeDutiesReasonByBrand: Map<Token<BRAND>, FreeDutiesReason?> = mapOf(),
        ddpWhitelistedByBrandToken: Map<Token<BRAND>, Boolean> = mapOf(),
    ): Map<Token<BRAND>, Disclaimer> {
        return producer.produce(
            retailer = retailer,
            brands = mapOf(brandToken to brand, otherBrandToken to otherBrand),
            brandCarts = brandCarts,
            destinationCountry = destinationCountry,
            displayCurrency = CurrencyUnit.USD,
            estimatedDutiesAndTaxesForBrand = estimatedDutiesAndTaxesForBrand,
            freeDutiesReasonByBrand = freeDutiesReasonByBrand,
            ddpWhitelistedByBrandToken = ddpWhitelistedByBrandToken,
        )
    }

    private fun brandCart(brandToken: Token<BRAND>, itemCount: Int): BrandCart {
        return BrandCart(
            brandToken = brandToken.id,
            items = List(itemCount) { CartItem(brandToken = brandToken.id) },
        )
    }
}
