package com.faire.carts.validators

import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.carts.v2.CartProductCustomization
import com.faire.catalogs.products.ProductCustomizationDefaults.DEFAULT_RETAILER_INPUT_MAX_CHARS
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.common.toToken
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * An answer is stale when the question's type changed, a TEXT answer exceeds the current limit,
 * a LIST answer's choice is no longer active, an IMAGE answer has no file, or the question's
 * content fingerprint differs from the one recorded when the answer was created. Fingerprints exclude position,
 * charges, required and limits, so reordering never invalidates. A missing required answer is
 * [MissingRequiredCustomizationCartItemValidator]'s concern.
 */
@Singleton
internal class StaleCustomizationValueCartItemValidator @Inject internal constructor(
    private val cartItemIssueBuilder: CartItemIssueBuilder,
) : CartItemValidator {
    override fun match(cartItem: CartItemForValidation, retailer: RetailerForValidation?): Boolean {
        val appliedCustomizationsByToken = cartItem.appliedCustomizations.associateBy { it.token }

        return cartItem.customizations.any { itemCustomization ->
            val productCustomizationToken = itemCustomization.productCustomizationToken
                ?.toToken<PRODUCT_CUSTOMIZATION>()
                ?: return@any false
            val productCustomization = appliedCustomizationsByToken[productCustomizationToken] ?: return@any false
            val answeredHash = cartItem.answeredCustomizationContentHashes[productCustomizationToken]
            isStale(itemCustomization, productCustomization, answeredHash)
        }
    }

    override fun createIssue(cartItem: CartItemForValidation, retailer: RetailerForValidation?): CartItemIssue {
        return cartItemIssueBuilder.staleCustomizationValue()
    }

    private fun isStale(
        itemCustomization: ItemCustomization,
        productCustomization: CartProductCustomization,
        answeredHash: String?,
    ): Boolean {
        val answeredType = itemCustomization.type
        if (answeredType != null && answeredType != productCustomization.type) return true

        if (isStaleByContentHashChange(answeredHash, productCustomization.contentHash)) {
            return true
        }

        return when (productCustomization.type) {
            CustomizationType.TEXT -> {
                val value = itemCustomization.value_
                val length = value?.codePointCount(0, value.length) ?: 0
                length > (productCustomization.retailerInputMaxChars ?: DEFAULT_RETAILER_INPUT_MAX_CHARS)
            }
            CustomizationType.LIST -> {
                val allowedValueToken = itemCustomization.allowedValueToken
                    ?.toToken<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
                val activeAllowedValueTokens = productCustomization.activeAllowedValueTokens ?: setOf()
                allowedValueToken == null || allowedValueToken !in activeAllowedValueTokens
            }
            CustomizationType.IMAGE -> itemCustomization.fileToken.isNullOrBlank()
            else -> false
        }
    }

    private fun isStaleByContentHashChange(answeredHash: String?, currentHash: String?): Boolean {
        if (answeredHash == null || currentHash == null) return false
        if (answeredHash == currentHash) return false

        val answeredVersion = answeredHash.substringBefore(':')
        val currentVersion = currentHash.substringBefore(':')

        return answeredVersion == currentVersion
    }
}
