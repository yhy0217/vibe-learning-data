package com.faire.carts.producers

import com.faire.carts.v2.BrandStats
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.money.moneyOf
import com.faire.core.money.plus
import com.faire.core.money.sumByFaireMoney
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.FaireMoney
import org.joda.money.CurrencyUnit

internal data class BrandInsiderProgress(
    val totalsByBrand: Map<Token<BRAND>, FaireMoney>,
    val brandsWithStaticThreshold: Set<Token<BRAND>>,
)

internal object BrandInsiderProgressResolver {
    fun resolve(
        brandCartsV2: List<BrandCartV2>,
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStats>,
        currencyUnit: CurrencyUnit,
        convertPromoValue: (FaireMoney) -> FaireMoney,
    ): BrandInsiderProgress {
        val brandCartsByBrand = brandCartsV2.associateBy { it.brandToken!!.toToken<BRAND>() }
        return BrandInsiderProgress(
            totalsByBrand = brandCartsByBrand.mapValues { (_, brandCartV2) ->
                totalWithPromos(brandCartV2, currencyUnit, convertPromoValue)
            },
            brandsWithStaticThreshold = brandCartsByBrand.keys
                .filter { brandStatsByBrandToken[it]?.hasShipmentsAllBelowMinimum() == true }
                .toSet(),
        )
    }

    private fun totalWithPromos(
        brandCartV2: BrandCartV2,
        currencyUnit: CurrencyUnit,
        convertPromoValue: (FaireMoney) -> FaireMoney,
    ): FaireMoney {
        val convertedPromoValue = brandCartV2.brandPromos.sumByFaireMoney(currencyUnit) {
            convertPromoValue(it.promotionValue ?: moneyOf(0, currencyUnit))
        }
        return brandCartV2.total?.plus(convertedPromoValue) ?: moneyOf(0, currencyUnit)
    }
}
