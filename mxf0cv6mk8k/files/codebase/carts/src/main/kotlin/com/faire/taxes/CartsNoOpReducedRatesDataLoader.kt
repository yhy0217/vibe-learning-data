package com.faire.taxes

import com.faire.api.ApiException.Companion.serverError
import com.faire.common.ProductTaxProfileData
import com.faire.common.Token
import com.faire.common.TokenType.ORDER_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.taxes.countries.ReducedRatesDataLoader
import jakarta.inject.Inject
import jakarta.inject.Singleton

/*
 * NOTE
 * This class is intentionally left unimplemented since, the carts service logic does not rely on the execution paths
 * that depend on CartsNoOpVatTaxServiceDataLoader. Taxes team is in the process of redesigning the code, so we should
 * be able to get rid of this dependency once that work stream is done.
 */
@Singleton
internal class CartsNoOpReducedRatesDataLoader @Inject internal constructor() : ReducedRatesDataLoader {
    override fun fetchTaxProfilesByOrderItemTokens(
        orderItemTokens: Collection<Token<ORDER_ITEM>>,
    ): Map<Token<ORDER_ITEM>, ProductTaxProfileData> {
        throw serverError("${this::fetchTaxProfilesByOrderItemTokens.name} is not implemented.")
    }

    override fun getTaxProfilesForOptions(
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ProductTaxProfileData> {
        throw serverError("${this::getTaxProfilesForOptions.name} is not implemented.")
    }
}
