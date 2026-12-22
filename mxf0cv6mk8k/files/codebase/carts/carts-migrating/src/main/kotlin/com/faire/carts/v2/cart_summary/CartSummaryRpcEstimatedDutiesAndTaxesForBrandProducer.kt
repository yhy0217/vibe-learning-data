package com.faire.carts.v2.cart_summary

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.CartDutiesTaxesFees
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.TaxDetail
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@TagProductArea(ProductArea.DUTIES)
@Singleton
class CartSummaryRpcEstimatedDutiesAndTaxesForBrandProducer @Inject internal constructor() : Producer {
    @Produces
    fun produce(dutiesTaxesFees: CartDutiesTaxesFees): Map<Token<BRAND>, List<TaxDetail>?> = dutiesTaxesFees.estimatedByBrand
}
