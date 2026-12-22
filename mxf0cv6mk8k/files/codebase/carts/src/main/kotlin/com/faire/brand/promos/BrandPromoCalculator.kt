package com.faire.brand.promos

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.compareTo
import com.faire.core.money.currencyUnit
import com.faire.money.MoneyChanger
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.FaireMoney
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_PROMOS)
internal class BrandPromoCalculator @Inject constructor(
    private val moneyChanger: MoneyChanger,
) {
    fun getEarnedPromo(
        cartAmount: FaireMoney,
        promoCollection: BrandPromoCollection,
    ): BrandPromo? {
        return promoCollection.promos.asSequence()
            .filter { promo ->
                val promoCurrency = promo.minimumAmount!!.currencyUnit()
                val cartAmountInPromoCurrency = moneyChanger.convert(cartAmount, promoCurrency)
                promo.minimumAmount!! <= cartAmountInPromoCurrency
            }
            .maxByOrNull { it.minimumCents!! }
    }

    fun getNextPromoToEarn(
        cartAmount: FaireMoney,
        promoCollection: BrandPromoCollection,
    ): BrandPromo? {
        return promoCollection.promos.asSequence()
            .filter { promo ->
                val promoCurrency = promo.minimumAmount!!.currencyUnit()
                val cartAmountInPromoCurrency = moneyChanger.convert(cartAmount, promoCurrency)
                promo.minimumAmount!! > cartAmountInPromoCurrency
            }
            .minByOrNull { it.minimumCents!! }
    }
}
