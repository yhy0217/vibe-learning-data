package com.faire.carts.context_panel

import com.faire.carts.availability.CartItemAvailabilityResolver
import com.faire.carts.persistence.BrandCartQueries
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbProduct
import com.faire.carts.persistence.DbProductOption
import com.faire.carts.persistence.ImageQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.context_panel.ContextPanelProductMapper.OptionOrderDetails
import com.faire.core.context_panel.ContextPanelProductMapper.ProductOrderDetails
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.ProductOptionDatabaseConstraints.VARIATION_FIELDS_BY_LOCALE_SEPARATOR
import com.faire.product.ProductOptionDatabaseConstraints.VARIATION_SEPARATOR
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

data class CartProductData(
    val products: List<ProductOrderDetails>,
    val shopCurrency: CurrencyUnit?,
    val retailerCurrency: CurrencyUnit?,
)

private val EMPTY_CART_PRODUCT_DATA = CartProductData(products = listOf(), shopCurrency = null, retailerCurrency = null)

@Singleton
internal class CartContextPanelDataFetcher @Inject constructor(
    private val transactor: Transactor,
    private val availabilityResolver: CartItemAvailabilityResolver,
) {
    fun fetchProductData(
        brandToken: Token<BRAND>,
        retailerToken: Token<RETAILER>,
        localeKey: LocaleKey,
    ): CartProductData {
        val availabilityFilter = availabilityResolver.resolveForActiveBrandCart(retailerToken, brandToken)

        return transactor.callReplicaReadOnly { session ->
            val dbBrandCart = BrandCartQueries.getActiveBrandCartWithRetailer(session, brandToken, retailerToken)
                ?: return@callReplicaReadOnly EMPTY_CART_PRODUCT_DATA
            val cartItems = dbBrandCart.items.filter {
                it.quantity > 0 && !availabilityFilter.excludes(it.productOptionToken, it.productCollectionToken)
            }
            val shopCurrency = cartItems.firstOrNull()?.brand?.shopCurrency
            val retailerCurrency = cartItems.firstOrNull()?.currency
            val productTokenToDbCartItems = cartItems.groupBy { it.productToken }
            val products = productTokenToDbCartItems.values.mapNotNull { buildProductOrderDetails(session, it, localeKey) }
            CartProductData(products = products, shopCurrency = shopCurrency, retailerCurrency = retailerCurrency)
        }
    }

    private fun buildProductOrderDetails(
        session: ReadSession,
        dbCartItems: List<DbCartItem>,
        localeKey: LocaleKey,
    ): ProductOrderDetails? {
        if (dbCartItems.isEmpty()) return null
        val dbProduct = dbCartItems.first().product
        return ProductOrderDetails(
            token = dbProduct.token,
            localizedName = getProductLocalizedName(session, dbProduct, localeKey),
            hasOnlyDefaultOption = dbCartItems.all { it.productOption.localizedVariationFields.isEmpty() },
            caseSize = dbProduct.unitMultiplier,
            imageUrl = dbProduct.bestImage?.url,
            optionsOrderDetails = dbCartItems.map { cartItem ->
                OptionOrderDetails(
                    localizedName = getProductOptionLocalizedName(session, cartItem.productOption, localeKey),
                    quantity = cartItem.quantity,
                    imageUrl = cartItem.productOption.bestImageToken?.let {
                        ImageQueries.findByTokenOrNull(session, it)?.url
                    },
                    singleItemPrice = cartItem.singleItemPrice,
                    testerPrice = cartItem.testerPrice(),
                    includesTester = cartItem.includesTester,
                )
            },
        )
    }

    private fun getProductLocalizedName(
        session: ReadSession,
        dbProduct: DbProduct,
        localeKey: LocaleKey,
    ): String {
        return dbProduct.localizedData.firstOrNull { it.localeId == localeKey }?.name
            ?: dbProduct.name
    }

    private fun getProductOptionLocalizedName(
        session: ReadSession,
        dbProductOption: DbProductOption,
        localeKey: LocaleKey,
    ): String {
        val localizedVariation = dbProductOption.localizedVariationFields.firstOrNull { it.cid.localeId == localeKey }
            ?: dbProductOption.localizedVariationFields.firstOrNull()
            ?: return ""
        /**
         * Style name contains the names for non-Size variations and styleGroupName contains the names for Size variations.
         * For example, a product option that has the variations: Color: red, Material: cotton, Size: small, will have
         * styleName = red, cotton and styleGroupName = small.
         * Our localized name should be red / cotton / small
         */
        val buildProductOptionNameWithWrongSeparator =
            listOf(localizedVariation.styleName, localizedVariation.styleGroupName)
                .filter { it != "" }
                .joinToString(VARIATION_FIELDS_BY_LOCALE_SEPARATOR)
        return buildProductOptionNameWithWrongSeparator.replace(VARIATION_FIELDS_BY_LOCALE_SEPARATOR, VARIATION_SEPARATOR)
    }
}
