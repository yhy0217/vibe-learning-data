package com.faire.carts.producers

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.address.StateOrProvinceData
import com.faire.carts.CartBrandFixture
import com.faire.carts.v2.CartBrand
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.CartItem
import com.faire.shipments.data.ShippingCostAddressData
import com.faire.taxes.BrandTaxInformation
import com.faire.taxes.CoreTaxInformationGenerator
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CHECKOUT)
internal class CheckoutSummaryEligibleBrandsProducerTest {
    private val producer = CheckoutSummaryEligibleBrandsProducer()

    @Test
    fun `returns only the brands of the eligible cart items`() {
        val eligibleBrand = CartBrandFixture.create()
        val otherBrand = CartBrandFixture.create()

        val result = producer.produce(
            cartBrands = mapOf(eligibleBrand.token to eligibleBrand, otherBrand.token to otherBrand),
            cartItems = listOf(CartItem(brandToken = eligibleBrand.token.id)),
        )

        assertThat(result).isEqualTo(mapOf(eligibleBrand.token to eligibleBrand.toBrandProto()))
    }

    @Test
    fun `builds brands taxed from the default shipping address, like the cart brand`() {
        val cartBrand = CartBrandFixture.create(
            shipsFromAddress = ShippingCostAddressData(
                token = null,
                country = Country.CAN,
                state = StateOrProvinceData.CAN_ON.toProto(),
                city = null,
                postalCode = null,
                latLong = null,
                uspsType = null,
            ),
        )

        val taxInformation = taxInformationOf(cartBrand)
        val cartBrandTaxInformation = cartBrand.toBrandTaxInformation()
        assertThat(taxInformation.taxableCountry)
            .isEqualTo(Country.CAN)
            .isEqualTo(cartBrandTaxInformation.taxableCountry)
        assertThat(taxInformation.stateOrProvince)
            .isEqualTo(LegacyStateOrProvince.ON)
            .isEqualTo(cartBrandTaxInformation.stateOrProvince)
    }

    @Test
    fun `builds brands taxed from where they ship from when there is no default shipping address`() {
        val cartBrand = CartBrandFixture.create().copy(shipsFrom = Country.GBR, basedIn = Country.USA)

        assertThat(taxInformationOf(cartBrand).taxableCountry)
            .isEqualTo(Country.GBR)
            .isEqualTo(cartBrand.toBrandTaxInformation().taxableCountry)
    }

    private fun taxInformationOf(cartBrand: CartBrand): BrandTaxInformation {
        val brand = producer.produce(
            cartBrands = mapOf(cartBrand.token to cartBrand),
            cartItems = listOf(CartItem(brandToken = cartBrand.token.id)),
        ).getValue(cartBrand.token)
        return CoreTaxInformationGenerator.getBrandTaxInformation(brand, brandTaxFormInfo = null)
    }
}
