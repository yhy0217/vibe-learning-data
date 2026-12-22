package com.faire.carts.persistence

import com.faire.carts.taxes.TaxDetailData
import com.faire.carts.taxes.TaxDetailDataProjection
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.TaxDetail
import com.faire.carts.proto.TaxDetail as CartsTaxDetail

internal object TaxDetailQueries {
    fun findWiredByCartItemTokens(
        session: ReadSession,
        cartToken: Token<CART>,
        cartItemTokens: Collection<Token<CART_ITEM>>,
    ): Map<Token<CART_ITEM>, List<TaxDetail>> {
        return findTaxDetailsByCartItemTokens(session, cartToken, cartItemTokens)
            .groupBy { it.cartItemToken }
            .mapValues { (_, taxDetailsData) -> taxDetailsData.map { it.toTaxDetail() } }
    }

    fun findWiredCartsTaxDetailsByCartItemTokens(
        session: ReadSession,
        cartToken: Token<CART>,
        cartItemTokens: Collection<Token<CART_ITEM>>,
    ): Map<Token<CART_ITEM>, List<CartsTaxDetail>> {
        return findTaxDetailsByCartItemTokens(session, cartToken, cartItemTokens)
            .groupBy { it.cartItemToken }
            .mapValues { (_, taxDetailsData) -> taxDetailsData.map { it.toCartsTaxDetail() } }
    }

    private fun findTaxDetailsByCartItemTokens(
        session: ReadSession,
        cartToken: Token<CART>,
        cartItemTokens: Collection<Token<CART_ITEM>>,
    ): List<TaxDetailData> {
        return cartItemTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnProjectedCriteria(DbCartItemTaxDetailTable) { cartItemTaxDetails ->
                    val taxDetails = join(cartItemTaxDetails.taxDetail)
                    addIn(cartItemTaxDetails.cid.cartItemToken, chunk)
                    addEq(taxDetails.cartToken, cartToken)
                    project(
                        TaxDetailDataProjection.create(
                            token = taxDetails.token,
                            sourceVersion = taxDetails.sourceVersion,
                            taxType = taxDetails.taxType,
                            name = taxDetails.name,
                            description = taxDetails.description,
                            amountCents = taxDetails.amountCents,
                            taxableValueCents = taxDetails.taxableValueCents,
                            currency = taxDetails.currency,
                            cartItemToken = cartItemTaxDetails.cid.cartItemToken,
                        ),
                    )
                }.list()
            }
    }
}
