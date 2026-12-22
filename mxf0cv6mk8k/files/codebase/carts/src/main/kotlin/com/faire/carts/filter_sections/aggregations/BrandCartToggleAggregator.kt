package com.faire.carts.filter_sections.aggregations

import com.faire.carts.persistence.BrandCartQueries.addBaseAggregationCriteria
import com.faire.carts.persistence.DbBrandCartEntityQueryScope
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.persistence.DbBrandCartTableDefType
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject

internal abstract class BrandCartToggleAggregator(
    private val optionKeyPrefix: String,
    private val optionValue: String,
) : CartAggregator {
    @Inject
    private lateinit var transactor: Transactor

    protected abstract fun DbBrandCartEntityQueryScope.applyAggregationCriteria(
        brandCarts: DbBrandCartTableDefType,
    )

    final override fun computeAggregations(retailerToken: Token<RETAILER>, cartToken: Token<CART>): AggregationResult {
        return transactor.callPrimaryReadOnly { session ->
            val hasResult = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addBaseAggregationCriteria(brandCarts, cartToken)

                applyAggregationCriteria(brandCarts)
            }.exists()

            getAggregation(hasResult)
        }
    }

    private fun getAggregation(hasResult: Boolean): BooleanAggregation = BooleanAggregation(optionKeyPrefix, optionValue, hasResult)
}
