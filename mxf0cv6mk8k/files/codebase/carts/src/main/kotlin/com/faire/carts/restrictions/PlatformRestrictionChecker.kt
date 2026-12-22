package com.faire.carts.restrictions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.brand.restrictions.BrandRestrictions.BrandRestrictionsBrand
import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.v2.CartProductOptionForCartUpdate
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.localization.StringTranslator
import com.faire.proto.data.BrandRestrictionReason
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Verifies that cart item updates don't violate platform restrictions
 * (online-only, social-seller, business-use-buyer).
 *
 * This is intentionally separate from [com.faire.brand.restrictions.BrandRestrictionRules],
 * which is used for display filtering. The key difference is in relationship bypass logic:
 * - BrandRestrictionRules bypasses restrictions for knowledge graph connections,
 *   Faire Direct relationships, and previous orders.
 * - This checker only bypasses restrictions for explicitly confirmed brand relationships
 *   (PRE_EXISTING, TRADE_SHOW, INVOICE, ELEVATE, BRAND_ATTESTED_EXISTING_CUSTOMER).
 *
 * The cart add-to-cart blocking is intentionally more restrictive than display filtering.
 */
@Singleton
internal class PlatformRestrictionChecker @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val dataLoader: DataLoader,
) {

    fun verifyRestrictions(
        cartRetailer: CartRetailer?,
        cartItems: List<UpdateRequestCartItem>,
        productOptionTokenToProductOption: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>,
    ) {
        if (cartRetailer == null) return
        if (!cartRetailer.hasAnyPlatformRestriction()) return

        val brandTokensWithPositiveQuantity = cartItems.asSequence()
            .filter { it.quantity > 0 }
            .map { productOptionTokenToProductOption.getValue(it.productOptionToken).brandToken }
            .toList()

        if (brandTokensWithPositiveQuantity.isEmpty()) return

        val brandsToCheck = dataLoader.loadBrandsToCheck(
            retailerToken = cartRetailer.token,
            brandTokens = brandTokensWithPositiveQuantity,
        )

        for ((reason, config) in PLATFORM_RESTRICTION_CONFIGS) {
            if (!config.isActive(cartRetailer)) continue
            val restrictedBrand = brandsToCheck.firstOrNull { config.brandViolates(it) } ?: continue
            throw badRequest(
                stringTranslator.get(
                    config.errorKey,
                    restrictedBrand.nonLocalizedName ?: restrictedBrand.token.id,
                    cartRetailer.name!!,
                ),
                debugMessage = config.debugMessageTemplate.format(restrictedBrand.token, cartRetailer.token),
            )
        }
    }

    interface DataLoader {
        fun loadBrandsToCheck(
            retailerToken: Token<RETAILER>,
            brandTokens: List<Token<BRAND>>,
        ): List<BrandRestrictionsBrand>
    }
}

internal data class PlatformRestrictionConfig(
    val errorKey: String,
    val debugMessageTemplate: String,
    val isActive: (CartRetailer) -> Boolean,
    val brandViolates: (BrandRestrictionsBrand) -> Boolean,
)

private val PLATFORM_RESTRICTION_CONFIGS: Map<BrandRestrictionReason, PlatformRestrictionConfig> = mapOf(
    BrandRestrictionReason.ONLINE_ONLY to PlatformRestrictionConfig(
        errorKey = "cart.errors.online_only_retailer",
        debugMessageTemplate = "%s is not available for online only retailer %s",
        isActive = { retailer -> retailer.onlineOnly },
        brandViolates = { it.forbidsOnlineOnlyRetailers },
    ),
    BrandRestrictionReason.SOCIAL_SELLER to PlatformRestrictionConfig(
        errorKey = "cart.errors.social_seller_retailer",
        debugMessageTemplate = "%s is not available for social seller retailer %s",
        isActive = { retailer -> retailer.socialSeller },
        brandViolates = { it.forbidsSocialMediaOnlyRetailers },
    ),
    BrandRestrictionReason.BUSINESS_USE_BUYER to PlatformRestrictionConfig(
        errorKey = "cart.errors.business_use_buyer_retailer",
        debugMessageTemplate = "%s is not available for business-use buyer retailer %s",
        isActive = { retailer -> retailer.hasBusinessUseBuyerRestriction() },
        brandViolates = { it.forbidsBusinessUseBuyers },
    ),
)
