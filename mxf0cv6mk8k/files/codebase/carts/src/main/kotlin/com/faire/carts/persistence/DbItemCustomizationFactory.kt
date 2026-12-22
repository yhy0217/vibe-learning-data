package com.faire.carts.persistence

import com.faire.api.ApiException.Companion.badRequest
import com.faire.brand.catalog.BrandCatalogCurrencyProvider
import com.faire.carts.pricing.CartProductCustomizationPriceProvider
import com.faire.carts.v2.CartProductCustomization
import com.faire.common.Token
import com.faire.common.TokenType.ITEM_CUSTOMIZATION
import com.faire.common.toToken
import com.faire.core.money.currencyUnit
import com.faire.persistence.WriteSession
import com.faire.product.GeoSpecificPricing
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ItemCustomization
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class DbItemCustomizationFactory @Inject internal constructor(
    private val customizationPriceProvider: CartProductCustomizationPriceProvider,
    private val brandCatalogCurrencyProvider: BrandCatalogCurrencyProvider,
    private val geoSpecificPricing: GeoSpecificPricing,
) {
    fun createOrUpdate(
        session: WriteSession,
        token: Token<ITEM_CUSTOMIZATION>,
        dbCartItem: DbCartItem,
        productCustomization: CartProductCustomization,
        itemCustomization: ItemCustomization,
        refreshContentHash: Boolean,
    ): DbItemCustomization {
        val dbItemCustomization = if (itemCustomization.token == null) {
            val dbItemCustomization = DbItemCustomization().apply {
                this.token = token
                cartItem = dbCartItem
                cart = dbCartItem.cart
                productCustomizationToken = productCustomization.token
            }

            dbItemCustomization
        } else {
            val existingCustomization = ItemCustomizationQueries.findByToken(
                session,
                itemCustomization.token!!,
            )

            if (existingCustomization.productCustomizationToken != productCustomization.token) {
                throw badRequest(
                    "Cannot change what product customization this item customization belongs to;" +
                        " trying to change existing customization [${itemCustomization.token}] from" +
                        " product ${existingCustomization.productCustomizationToken} to" +
                        " product ${productCustomization.token}",
                )
            }
            if (existingCustomization.cartItem?.token != dbCartItem.token) {
                throw badRequest(
                    "Cannot change what cart item this item customization belongs to;" +
                        " trying to change existing customization [${itemCustomization.token}] from" +
                        " product ${existingCustomization.productCustomizationToken} to" +
                        " product ${productCustomization.token}",
                )
            }

            existingCustomization
        }

        val retailer = dbCartItem.cart.retailer
        val customizationCharge = customizationPriceProvider.get(
            productCustomization = productCustomization,
            retailerCountry = retailer?.country,
            priceGeoConstraint = if (retailer == null) {
                geoSpecificPricing.getDominantPriceGeoConstraintForCurrencyUnitOrThrow(
                    brandCatalogCurrencyProvider.get(productCustomization.brandToken),
                )
            } else {
                null
            },
        ) ?: if (itemCustomization.token != null) { // only give a default for update action
            FaireMoney(0, (retailer?.currencyUnit ?: dbCartItem.currency).code)
        } else {
            throw badRequest("Customization charge for customization ${itemCustomization.token} not found")
        }

        if (itemCustomization.token == null || refreshContentHash) {
            dbItemCustomization.productCustomizationContentHash = productCustomization.contentHash
        }
        dbItemCustomization.additionalChargeAmountCents = customizationCharge.amountCents!!
        dbItemCustomization.currency = customizationCharge.currencyUnit()
        dbItemCustomization.type = itemCustomization.type!!
        dbItemCustomization.value = itemCustomization.value_!!
        if (itemCustomization.fileToken != null) {
            dbItemCustomization.fileToken = itemCustomization.fileToken!!.toToken()
        }
        if (itemCustomization.allowedValueToken != null) {
            dbItemCustomization.allowedValueToken = itemCustomization.allowedValueToken!!.toToken()
        }

        session.save(dbItemCustomization)
        return dbItemCustomization
    }
}
