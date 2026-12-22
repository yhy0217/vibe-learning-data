package com.faire.carts.v2.cart_summary

import com.faire.carts.brokerageFeesAmount
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullValues
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.TaxDetail
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@TagProductArea(ProductArea.DUTIES)
@Singleton
class BrokerageFeesByBrandProducer @Inject internal constructor() : Producer {
    @Produces
    fun produce(
        @CurrentUser currency: CurrencyUnit,
        estimatedDutiesTaxesAndFeesForBrand: Map<Token<BRAND>, List<TaxDetail>?>,
    ): Map<Token<BRAND>, FaireMoney> {
        return estimatedDutiesTaxesAndFeesForBrand.mapNotNullValues { (_, dutiesTaxesFees) ->
            dutiesTaxesFees.brokerageFeesAmount(currency)
        }
    }
}
