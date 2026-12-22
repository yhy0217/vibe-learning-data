package com.faire.carts.taxes

import com.faire.api.ApiException
import com.faire.api.requireRequestNotNull
import com.faire.carts.DutiesAndTaxesType.Companion.BROKERAGE_FEE_TYPES
import com.faire.carts.TaxDetailEvent
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.persistence.DbTaxDetail
import com.faire.carts.persistence.DbTaxDetailTable
import com.faire.carts.proto.SetBrokerageFeeForBrandCartRequest
import com.faire.carts.proto.SetTaxDetailsRequest
import com.faire.carts.proto.TaxDetail
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.TAX_DETAIL
import com.faire.common.toCurrencyUnit
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.DUTIES)
internal class TaxDetailsService @Inject constructor(
    private val transactor: Transactor,
    private val taxDetailsForBrandCartCache: TaxDetailsForBrandCartCache,
) {
    fun getTaxDetailsForBrandCarts(
        cartToken: Token<CART>,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, List<TaxDetail>> {
        return taxDetailsForBrandCartCache.getTaxDetailsForBrandCarts(cartToken, brandTokens)
    }

    fun setTaxDetails(request: SetTaxDetailsRequest) {
        if (request.cartItemTaxDetails.any { it.cartItemToken == null }) {
            throw ApiException.badRequest("Cart item token is required")
        }
        val taxDetailsByBrandCart = transactor.callPrimary { session ->
            val cartItemTokens = request.cartItemTaxDetails.map { it.cartItemToken!!.toToken<CART_ITEM>() }
            val dbCartItems = cartItemTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                .flatMap { chunk ->
                    session.createYawnCriteria(DbCartItemTable) { cartItem ->
                        addIn(cartItem.token, chunk)
                    }.list()
                }
                .associateBy { it.token }

            val notFoundTokens = cartItemTokens.minus(dbCartItems.keys)
            if (notFoundTokens.isNotEmpty()) {
                throw ApiException.notFound(message = "Missing cart items with tokens $notFoundTokens")
            }

            val allDbTaxDetails = mutableMapOf<Pair<Token<CART>, Token<BRAND>>, MutableList<DbTaxDetail>>()

            for (cartItemTaxDetails in request.cartItemTaxDetails) {
                val dbCartItem = dbCartItems.getValue(cartItemTaxDetails.cartItemToken!!.toToken())
                val dbTaxDetails = maybeCreateTaxDetails(session, dbCartItem, cartItemTaxDetails.taxDetails)
                dbCartItem.setTaxDetails(session, dbTaxDetails)

                val brandToken = dbCartItem.brandToken
                val key = dbCartItem.cartToken to brandToken
                allDbTaxDetails.getOrPut(key) { mutableListOf() }.addAll(dbTaxDetails)
            }

            allDbTaxDetails
        }

        for ((brandCartKey, dbTaxDetails) in taxDetailsByBrandCart) {
            val (cartToken, brandToken) = brandCartKey
            val taxDetailProtos = dbTaxDetails.map { it.toCartsTaxDetail() }
            taxDetailsForBrandCartCache.setTaxDetailsForBrandCart(cartToken, brandToken, taxDetailProtos)
        }
    }

    private fun DbTaxDetail.toCartsTaxDetail(): TaxDetail {
        return TaxDetail(
            token = token.id,
            taxType = taxType,
            name = name,
            description = description,
            amount = amount,
            taxableValue = taxableValue,
            sourceVersion = sourceVersion,
        )
    }

    private fun maybeCreateTaxDetails(
        session: WriteSession,
        dbCartItem: DbCartItem,
        taxDetails: List<TaxDetail>,
    ): Collection<DbTaxDetail> {
        return DbTaxDetail.Factory.syncOrCreate(session, taxDetails.map { toTaxDetailEvent(session, dbCartItem, it) })
    }

    private fun toTaxDetailEvent(
        session: WriteSession,
        dbCartItem: DbCartItem,
        taxDetailProto: TaxDetail,
    ): TaxDetailEvent {
        return TaxDetailEvent(
            token = taxDetailProto.token!!.toToken(),
            cartToken = dbCartItem.cartToken,
            sourceVersion = taxDetailProto.sourceVersion!!,
            taxType = taxDetailProto.taxType,
            name = taxDetailProto.name,
            taxableValueCents = taxDetailProto.taxableValue!!.amountCents!!,
            description = taxDetailProto.description,
            amountCents = taxDetailProto.amount!!.amountCents!!,
            currency = taxDetailProto.amount!!.currency!!.toCurrencyUnit()!!,
            brandToken = dbCartItem.brandToken,
        )
    }

    /**
     * Sets brokerage fee estimates for a brand cart using the tax details table.
     * Clears any existing brokerage fee type tax details (ESTIMATED_BROKERAGE_FEES, GUARANTEED_FEES)
     * for the brand cart and replaces them with the provided tax details.
     */
    fun setBrokerageFeeForBrandCart(request: SetBrokerageFeeForBrandCartRequest) {
        requireRequestNotNull(request.cartToken) { "Cart token is required" }
        requireRequestNotNull(request.brandToken) { "Brand token is required" }

        val cartToken = request.cartToken!!.toToken<CART>()
        val brandToken = request.brandToken!!.toToken<BRAND>()

        transactor.callPrimary { session ->
            // Convert to create/sync tax details events
            val events = request.taxDetails.map { taxDetail ->
                toBrokerageFeeTaxDetailEvent(cartToken, brandToken, taxDetail)
            }

            // Delete stale brokerage fee tax details for this brand (not in the new set)
            deleteBrokerageFeeTaxDetailsForBrandCart(
                session = session,
                cartToken = cartToken,
                brandToken = brandToken,
                keepTokens = events.map { it.token },
            )

            // Create or update tax details in request
            DbTaxDetail.Factory.syncOrCreate(session, events)
        }
    }

    /**
     * Deletes brokerage fee tax details for a specific brand cart, keeping only the specified tokens.
     * Only deletes tax details with taxType in BROKERAGE_FEE_TYPES (ESTIMATED_BROKERAGE_FEES, GUARANTEED_FEES).
     * Used to clean up stale brokerage fee estimates when syncing new estimates.
     */
    private fun deleteBrokerageFeeTaxDetailsForBrandCart(
        session: WriteSession,
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
        keepTokens: Collection<Token<TAX_DETAIL>>,
    ) {
        val taxDetailsToDelete = session.createYawnCriteria(DbTaxDetailTable) { taxDetailTable ->
            addEq(taxDetailTable.cartToken, cartToken)
            addEq(taxDetailTable.brandToken, brandToken)
            addIn(taxDetailTable.taxType, BROKERAGE_FEE_TYPES)
            if (keepTokens.isNotEmpty()) {
                addNotIn(taxDetailTable.token, keepTokens)
            }
        }.list()

        for (taxDetail in taxDetailsToDelete) {
            session.delete(taxDetail)
        }
    }

    private fun toBrokerageFeeTaxDetailEvent(
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
        taxDetail: TaxDetail,
    ): TaxDetailEvent {
        return TaxDetailEvent(
            token = taxDetail.token!!.toToken(),
            cartToken = cartToken,
            sourceVersion = taxDetail.sourceVersion!!,
            taxType = taxDetail.taxType,
            name = taxDetail.name,
            taxableValueCents = taxDetail.taxableValue!!.amountCents!!,
            description = taxDetail.description,
            amountCents = taxDetail.amount!!.amountCents!!,
            currency = taxDetail.amount!!.currency!!.toCurrencyUnit()!!,
            brandToken = brandToken,
        )
    }
}
