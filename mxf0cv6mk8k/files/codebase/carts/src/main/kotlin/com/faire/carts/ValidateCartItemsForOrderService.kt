package com.faire.carts

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.requireRequestNotNull
import com.faire.carts.issues.legacyStyleName
import com.faire.carts.issues.toCartItemForValidation
import com.faire.carts.issues.toRetailerForValidation
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbBrandInvoiceTable
import com.faire.carts.persistence.DbCart
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.persistence.ProductCustomizationContentHashQueries
import com.faire.carts.proto.ValidateCartItemsForOrderRequest
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ValidateCartItemsForOrderService @Inject internal constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val cartItemGroupKeyFactory: CartItemGroupKeyFactory,
) {

    fun loadValidationParams(
        session: ReadSession,
        dbCart: DbCart,
        dbCartItems: Collection<DbCartItem>,
        itemTokensToValidate: List<Token<CART_ITEM>>,
    ): OrderCartValidationParams {
        val notFoundTokens = itemTokensToValidate.minus(dbCartItems.mapToSet { it.token })
        if (notFoundTokens.isNotEmpty()) {
            throw notFound(message = "Missing cart items with tokens $notFoundTokens")
        }

        val styleKeysByProductOptionToken = cartItemGroupKeyFactory.styleKeysFromSession(
            session = session,
            legacyStyleNamesByProductOptionToken = dbCartItems.associate {
                it.productOptionToken to it.legacyStyleName()
            },
        )
        val contentHashesByProductCustomizationToken = ProductCustomizationContentHashQueries
            .findContentHashesByProductCustomizationToken(
                session,
                dbCartItems.flatMap { dbCartItem -> dbCartItem.appliedCustomizations.map { it.token } },
            )
        val cartItems = dbCartItems.mapToSet {
            it.toCartItemForValidation(
                wireAdapter = wireAdapter,
                styleKey = styleKeysByProductOptionToken[it.productOptionToken],
                contentHashesByProductCustomizationToken = contentHashesByProductCustomizationToken,
            )
        }

        val retailer = dbCart.retailer?.toRetailerForValidation()
        val isForBrandInvoice = session.createYawnCriteria(DbBrandInvoiceTable) { brandInvoices ->
            addEq(brandInvoices.cartToken, dbCart.token)
        }.exists()

        return OrderCartValidationParams(
            cartItems = cartItems,
            retailer = retailer,
            isForBrandInvoice = isForBrandInvoice,
            isForPurchaseOrder = dbCart.isForPurchaseOrder,
        )
    }

    fun loadValidationParams(request: ValidateCartItemsForOrderRequest): OrderCartValidationParams {
        val cartToken = requireRequestNotNull(request.token) { "Missing cart token" }

        return transactor.callPrimaryReadOnly { session ->
            val dbCart = CartQueries.findByToken(session, cartToken)
            val itemTokensToValidate = request.itemTokens.map { it.toToken<CART_ITEM>() }
            val dbCartItems = itemTokensToValidate
                .chunked(CrdbConstants.READ_BATCH_SIZE)
                .flatMap { itemTokens ->
                    session.createYawnCriteria(DbCartItemTable) { cartItems ->
                        addIn(cartItems.token, itemTokens)
                    }.list()
                }

            loadValidationParams(session, dbCart, dbCartItems, itemTokensToValidate)
        }
    }
}
