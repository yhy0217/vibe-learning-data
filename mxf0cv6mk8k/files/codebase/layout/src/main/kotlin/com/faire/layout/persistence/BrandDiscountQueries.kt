package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_DISCOUNT
import com.faire.common.TokenType.BRAND_SPECIFIC_CREDIT
import com.faire.common.TokenType.RETAILER
import com.faire.common.filterNotNullKeys
import com.faire.common.filterNotNullValues
import com.faire.core.money.moneyOf
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandDiscount
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.FaireMoney
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnRestrictions
import org.joda.money.CurrencyUnit

internal object BrandDiscountQueries :
    EntityWithTokenQueries<DbBrandDiscount, BRAND_DISCOUNT>(DbBrandDiscount::class.java) {
    @YawnProjection
    data class BrandDiscountQueryResult(
        val brandToken: Token<BRAND>,
        val retailerTotalMinor: Long,
    )

    fun hasUsedFaireDirectPercentageDiscount(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        retailerCurrency: CurrencyUnit,
        brandToken: Token<BRAND>,
    ): Boolean {
        return session.createYawnCriteria(DbBrandDiscountTable) { discounts ->
            val brandOrders = join(discounts.brandOrder)
            addEq(discounts.type, BrandDiscount.Type.ELEVATE_SIGNUP)
            addIsNull(discounts.orderItemToken)
            addEq(brandOrders.retailerToken, retailerToken)
            addEq(discounts.retailerCurrency, retailerCurrency)
            addEq(brandOrders.brandToken, brandToken)
            addNotEq(brandOrders.state, BrandOrder.State.CANCELED)
            addOr(
                YawnRestrictions.gt(discounts.amountBps, 0L),
                YawnRestrictions.gt(discounts.retailerAmountMinor, 0L),
            )
        }.exists()
    }

    fun getAppliedCreditAmounts(
        session: ReadSession,
        creditTokens: Set<Token<BRAND_SPECIFIC_CREDIT>>,
    ): Map<Token<BRAND_SPECIFIC_CREDIT>, Long> {
        if (creditTokens.isEmpty()) return mapOf()

        return creditTokens.chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE).flatMap { chunk ->
            session.createYawnProjectedCriteria(DbBrandDiscountTable) { discounts ->
                addEq(discounts.type, BrandDiscount.Type.BRAND_SPECIFIC_CREDIT)
                addIn(discounts.appliedBrandSpecificCreditToken, chunk)
                project(
                    YawnProjections.pair(
                        YawnProjections.groupBy(discounts.appliedBrandSpecificCreditToken),
                        YawnProjections.sum(discounts.retailerAmountMinor),
                    ),
                )
            }.list()
        }.toMap().filterNotNullKeys().filterNotNullValues()
    }

    fun getUsedDiscountRetailerAmount(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        retailerCurrency: CurrencyUnit,
        brandTokens: Set<Token<BRAND>>,
        type: BrandDiscount.Type,
    ): Map<Token<BRAND>, FaireMoney> {
        return session.createYawnProjectedCriteria(DbBrandDiscountTable) { discounts ->
            val brandOrders = join(discounts.brandOrder)
            addEq(discounts.type, type)
            addIsNull(discounts.orderItemToken)
            addEq(brandOrders.retailerToken, retailerToken)
            addEq(discounts.retailerCurrency, retailerCurrency)
            addIn(brandOrders.brandToken, brandTokens)
            addNotEq(brandOrders.state, BrandOrder.State.CANCELED)
            project(
                BrandDiscountQueries_BrandDiscountQueryResultProjection.create(
                    brandToken = YawnProjections.groupBy(brandOrders.brandToken),
                    retailerTotalMinor = YawnProjections.sum(discounts.retailerAmountMinor),
                ),
            )
        }
            .list()
            .associate { it.brandToken to moneyOf(it.retailerTotalMinor, retailerCurrency) }
    }
}
