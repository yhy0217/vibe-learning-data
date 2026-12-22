package com.faire.layout_compiler.product_tiles.adapters

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toJodaCurrencyUnit
import com.faire.common.toToken
import com.faire.enrichment.brands.EnrichmentBrand
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
class EnrichmentBrandProducer @Inject constructor() : Producer {
    @Produces
    fun produces(layoutBrands: List<LayoutBrand>): Map<Token<BRAND>, EnrichmentBrand> {
        return layoutBrands.associate { it.token!!.toToken<BRAND>() to it.toEnrichmentBrand() }
    }
}

private fun LayoutBrand.toEnrichmentBrand(): EnrichmentBrand {
    return EnrichmentBrand(
        token = token!!.toToken(),
        name = name!!,
        shipsFromCountry = shipsFromCountry?.let { Country.from(it) },
        basedInCountry = basedInCountry?.let { Country.from(it) },
        madeInCountry = madeInCountry?.let { Country.from(it) },
        firstOrderMinimumAmountCents = firstOrderMinimumAmount?.amountCents,
        reorderMinimumAmountCents = reorderMinimumAmount?.amountCents,
        minimums = minimums,
        shopCurrency = shopCurrency?.toJodaCurrencyUnit(),
        forbidsOnlineOnlyRetailers = forbidsOnlineOnlyRetailers ?: false,
        forbidsBusinessUseBuyers = forbidsBusinessUseBuyers,
        activeProductsCount = activeProductsCount,
        profileImage = profileImage,
        // Not used in backend tile enrichment
        squaredImage = null,
        fulfilledByFaireStatus = fulfilledByFaireStatus,
        basedInCity = basedInCity?.trim()?.takeUnless { it.isEmpty() },
        basedInState = LegacyStateOrProvince.from(basedInState),
    )
}
