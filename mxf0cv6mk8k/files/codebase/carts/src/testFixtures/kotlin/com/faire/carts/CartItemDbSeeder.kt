package com.faire.carts

import com.faire.carts.persistence.DbCartItem
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime

@Singleton
class CartItemDbSeeder @Inject internal constructor(
    private val transactor: Transactor,
    private val clock: Clock,
) {
    fun seed(
        cartToken: Token<CART>,
        productToken: Token<PRODUCT> = Token.generate(),
        productOptionToken: Token<PRODUCT_OPTION> = Token.generate(),
        productCollectionToken: Token<PREPACK>? = null,
        quantity: Long = 0L,
        addedToCartAt: DateTime = clock.currentDateTime(),
        brandToken: Token<BRAND> = Token.generate(),
        savedForLater: Boolean = false,
        lastModifiedByRetailerAt: DateTime? = null,
        checkedOutAt: DateTime? = null,
        brandCartToken: Token<BRAND_CART> = Token.generate(),
    ): Token<CART_ITEM> {
        val cartItemToken = Token.generate<CART_ITEM>()
        transactor.callPrimary { session ->
            val dbCartItem = DbCartItem().apply {
                token = cartItemToken
                id = Id.generate()
                this.cartToken = cartToken
                this.brandCartToken = brandCartToken
                this.brandToken = brandToken
                this.productToken = productToken
                this.productOptionToken = productOptionToken
                this.productCollectionToken = productCollectionToken
                this.addedToCartAt = addedToCartAt
                setQuantityForTesting(quantity)
                selected = true
                this.savedForLater = savedForLater
                this.lastModifiedByRetailerAt = lastModifiedByRetailerAt
                this.checkedOutAt = checkedOutAt
                setPrice(moneyOf(20_00L, USD), moneyOf(40_00L, USD))
                setIncludesTesterAndPrice(includesTester = false, testerPriceCents = null)
            }
            session.save(dbCartItem)
        }
        return cartItemToken
    }
}
