package com.faire.shipping.estimates

import com.faire.address.AddressFixtures
import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.money.moneyOf
import com.faire.core.protos.ShippingWindow
import com.faire.proto.data.Address
import com.faire.proto.data.ShippingCostEstimate
import com.faire.proto.data.ShippingEstimatePolicy
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.shipments.data.fromAddress
import com.faire.shipping.backend_views.ShippingAddressSeeder
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.proto.BrandContactInfo
import com.faire.shipping.proto.BrandShippingInfo
import com.faire.shipping.proto.GetShippingEstimatesRequest
import com.faire.shipping.proto.GetShippingEstimatesRequestResponse
import com.faire.shipping.proto.RetailerContactInfo
import com.faire.shipping.proto.ShippingCostEstimateAddress
import com.faire.shipping.proto.ShippingInferenceUnitItems
import com.faire.shipping.proto.ShippingProductOptionInfo
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import com.faire.proto.currency.CurrencyUnit as CurrencyUnitProto

data class EstimateBrand(
    val token: Token<BRAND>,
    val originAddress: Address?,
    val currency: CurrencyUnit,
    val isInternal: Boolean,
) {
    fun toBrandShippingInfo(): BrandShippingInfo {
        return BrandShippingInfo(
            brandToken = token.id,
            originAddress = originAddress,
            brandCurrency = currency.code,
            isInternal = isInternal,
            brandContactInfo = BrandContactInfo(company = "Brand ${token.id}", ownerName = "Brand Owner"),
        )
    }
}

data class EstimateRetailer(
    val token: Token<RETAILER>,
    val address: Address,
    val currency: CurrencyUnit,
)

@Singleton
class ShippingEstimateRequestFixture @Inject internal constructor(
    private val shippingBrandSeeder: ShippingBrandSeeder,
    private val shippingAddressSeeder: ShippingAddressSeeder,
) {
    fun createBrand(
        originAddress: Address? = AddressFixtures.USA_ADDRESS_CHICAGO,
        currency: CurrencyUnit = CurrencyUnit.USD,
        isInternal: Boolean = false,
    ): EstimateBrand {
        return EstimateBrand(
            token = shippingBrandSeeder.create(),
            originAddress = originAddress?.let { seedAddress(it) },
            currency = currency,
            isInternal = isInternal,
        )
    }

    fun withOriginAddress(brand: EstimateBrand, originAddress: Address): EstimateBrand {
        return brand.copy(originAddress = seedAddress(originAddress))
    }

    fun createRetailer(
        address: Address = AddressFixtures.USA_ADDRESS,
        currency: CurrencyUnit = CurrencyUnit.USD,
    ): EstimateRetailer {
        return EstimateRetailer(
            token = Token.generate(),
            address = seedAddress(address),
            currency = currency,
        )
    }

    private fun seedAddress(address: Address): Address {
        val country = Country.from(address.country)!!
        val token = shippingAddressSeeder.create(
            city = address.city!!,
            state = LegacyStateOrProvince.from(address.state),
            postalCode = address.postalCode!!,
            country = country,
        )
        return address.copy(token = token.id, iso3CountryCode = country.iso3166alpha3)
    }

    fun createProductOption(
        brand: EstimateBrand,
        wholesalePriceCents: Long = 100_00L,
        quantity: Long = 1L,
        isPreorderable: Boolean = false,
        shippingWindow: ShippingWindow? = null,
    ): ShippingProductOptionInfo {
        val wholesalePrice = moneyOf(wholesalePriceCents, CurrencyUnitProto.USD)
        return ShippingProductOptionInfo(
            brandToken = brand.token.id,
            productToken = Token.generate<PRODUCT>().id,
            productOptionToken = Token.generate<PRODUCT_OPTION>().id,
            wholesalePriceUsd = wholesalePrice,
            wholesalePriceRetailerCurrency = wholesalePrice,
            quantity = quantity,
            brandShipsFromCountry = ISO3166Alpha3.USA,
            isPreorderable = isPreorderable,
            shippingWindow = shippingWindow?.toProto(),
        )
    }

    fun inferenceUnit(
        brand: EstimateBrand,
        items: List<ShippingProductOptionInfo>,
        shippingWindow: ShippingWindow? = null,
    ): ShippingInferenceUnitItems {
        return ShippingInferenceUnitItems(
            brandToken = brand.token.id,
            shippingWindow = shippingWindow?.toProto(),
            items = items,
        )
    }

    fun request(
        retailer: EstimateRetailer,
        brands: List<EstimateBrand>,
        inferenceUnits: List<ShippingInferenceUnitItems>,
        shippingEstimatePolicy: ShippingEstimatePolicy,
        parentKey: String? = null,
    ): GetShippingEstimatesRequest {
        return GetShippingEstimatesRequest(
            retailerToken = retailer.token.id,
            retailerCurrency = retailer.currency.code,
            parentKey = parentKey,
            shippingAddress = ShippingCostEstimateAddress.fromAddress(retailer.address),
            inferenceUnits = inferenceUnits,
            shippingEstimatePolicy = shippingEstimatePolicy,
            brandShippingInfos = brands.map { it.toBrandShippingInfo() },
            destinationAddress = retailer.address,
            retailerContactInfo = RetailerContactInfo(company = "Retailer ${retailer.token.id}"),
        )
    }
}

fun GetShippingEstimatesRequestResponse.estimatedCostFor(brand: EstimateBrand): ShippingCostEstimate {
    return results.single { it.brandToken == brand.token.id }.costResult!!.estimatedCost!!
}
