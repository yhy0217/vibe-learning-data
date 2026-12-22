package com.faire.carts.taxes

import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.TAX_DETAIL
import com.faire.core.money.moneyOf
import com.faire.proto.data.TaxDetail
import com.faire.yawn.project.YawnProjection
import org.joda.money.CurrencyUnit
import com.faire.carts.proto.TaxDetail as CartsTaxDetail

@YawnProjection
internal data class TaxDetailData(
    val token: Token<TAX_DETAIL>,
    val sourceVersion: Long,
    val taxType: String?,
    val name: String?,
    val description: String?,
    val amountCents: Long,
    val taxableValueCents: Long,
    val currency: CurrencyUnit,
    val cartItemToken: Token<CART_ITEM>,
) {
    fun toTaxDetail(): TaxDetail {
        return TaxDetail(
            taxType = taxType,
            name = name,
            description = description,
            amountCents = amountCents,
            amount = moneyOf(amountCents, currency),
            taxableValue = moneyOf(taxableValueCents, currency),
        )
    }

    fun toCartsTaxDetail(): CartsTaxDetail {
        return CartsTaxDetail(
            token = token.id,
            taxType = taxType,
            name = name,
            description = description,
            amount = moneyOf(amountCents, currency),
            taxableValue = moneyOf(taxableValueCents, currency),
            sourceVersion = sourceVersion,
        )
    }
}
