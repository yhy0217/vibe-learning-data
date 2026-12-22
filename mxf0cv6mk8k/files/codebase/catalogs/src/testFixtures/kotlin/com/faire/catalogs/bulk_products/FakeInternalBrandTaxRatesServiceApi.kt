package com.faire.catalogs.bulk_products

import com.faire.brand.InternalBrandTaxRatesServiceApi
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.test.ResettableFake
import com.faire.common.toToken
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.retailers.internal_service.InternalGetBrandApplicableTaxCountryRequest
import com.faire.retailers.internal_service.InternalGetBrandApplicableTaxCountryResponse
import com.faire.retailers.internal_service.InternalGetBrandReducedTaxRatesRequest
import com.faire.retailers.internal_service.InternalGetBrandReducedTaxRatesResponse
import com.faire.retailers.internal_service.ReducedTaxRate
import com.faire.retrofit.FakeCall
import jakarta.inject.Inject
import jakarta.inject.Singleton
import retrofit2.Call
import java.util.concurrent.ConcurrentHashMap

@Singleton
class FakeInternalBrandTaxRatesServiceApi @Inject internal constructor() :
    InternalBrandTaxRatesServiceApi,
    ResettableFake {
    private val reducedRatesByBrand = ConcurrentHashMap<Token<BRAND>, List<ReducedTaxRate>>()

    override fun reset() {
        reducedRatesByBrand.clear()
    }

    fun setReducedRates(brandToken: Token<BRAND>, reducedRates: List<ReducedTaxRate>) {
        reducedRatesByBrand[brandToken] = reducedRates
    }

    override fun getReducedTaxRates(
        request: InternalGetBrandReducedTaxRatesRequest,
    ): Call<InternalGetBrandReducedTaxRatesResponse> {
        return FakeCall.mockSuccess {
            InternalGetBrandReducedTaxRatesResponse(
                reducedRates = reducedRatesByBrand[checkNotNull(request.brandToken).toToken()].orEmpty(),
            )
        }
    }

    override fun getApplicableTaxCountry(
        request: InternalGetBrandApplicableTaxCountryRequest,
    ): Call<InternalGetBrandApplicableTaxCountryResponse> {
        return FakeCall.mockSuccess {
            InternalGetBrandApplicableTaxCountryResponse(applicableTaxCountry = ISO3166Alpha3.USA)
        }
    }
}
