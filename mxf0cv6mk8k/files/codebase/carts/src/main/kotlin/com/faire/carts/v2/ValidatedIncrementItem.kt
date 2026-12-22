package com.faire.carts.v2

import com.faire.api.requireRequest
import com.faire.carts.UpdateCartClientLoggingData
import com.faire.carts.proto.AddOrIncrementCartItemsRequest
import com.faire.carts.proto.AddOrIncrementCartItemsRequest.IncrementItem
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType

/**
 * Represents an amount to increase a prepack or single option cart item
 */
sealed class ValidatedIncrementItem(
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
    val customizationData: List<CustomizationData>,
    val quantityIncrease: Long,
    val loggingData: UpdateCartClientLoggingData,
) {

    class IncrementPrepackItem internal constructor(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        customizations: List<CustomizationData>,
        quantityIncrease: Long,
        loggingData: UpdateCartClientLoggingData,
        val productCollectionToken: Token<PREPACK>,
    ) : ValidatedIncrementItem(brandToken, productToken, customizations, quantityIncrease, loggingData)

    class IncrementIndividualItem internal constructor(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        customizations: List<CustomizationData>,
        quantityIncrease: Long,
        loggingData: UpdateCartClientLoggingData,
        val productOptionToken: Token<PRODUCT_OPTION>,
    ) : ValidatedIncrementItem(brandToken, productToken, customizations, quantityIncrease, loggingData)

    companion object {
        fun buildValidatedItemsFromProtos(
            incrementItems: List<AddOrIncrementCartItemsRequest.IncrementItem>,
        ): List<ValidatedIncrementItem> {
            val validatedIncrementItems = mutableListOf<ValidatedIncrementItem>()
            for (incrementItem in incrementItems) {
                requireRequest(incrementItem.quantityIncrease != null) {
                    "Must have quantityIncrease"
                }
                requireRequest((incrementItem.productOptionToken == null) xor (incrementItem.productCollectionToken == null)) {
                    "Must have exactly one of productOptionToken and productCollectionToken"
                }
                // redact any token information - this endpoint operates solely on productCustomizationToken
                // not itemCustomizationToken. This is to prevent confusion cross service as
                // ItemCustomizations are used to refer to both orderItem customizations and cartItem customizations

                val customizations = incrementItem.customizationData.map { it.toCustomizationData() }

                if (incrementItem.productCollectionToken != null) {
                    validatedIncrementItems.add(
                        IncrementPrepackItem(
                            brandToken = incrementItem.brandToken!!.toToken(),
                            productToken = incrementItem.productToken!!.toToken(),
                            productCollectionToken = incrementItem.productCollectionToken!!.toToken(),
                            customizations = customizations,
                            quantityIncrease = incrementItem.quantityIncrease!!,
                            loggingData = UpdateCartClientLoggingData(
                                surface = incrementItem.surface,
                                surfaceVariant = incrementItem.surfaceVariant,
                                productContainerDefinition = incrementItem.productContainerDefinition,
                                surfaceViewId = incrementItem.surfaceViewId,
                                dataFetchIds = incrementItem.dataFetchId,
                                dataFetchCandidateId = incrementItem.dataFetchCandidateId,
                            ),
                        ),
                    )
                } else {
                    validatedIncrementItems.add(
                        IncrementIndividualItem(
                            brandToken = incrementItem.brandToken!!.toToken(),
                            productToken = incrementItem.productToken!!.toToken(),
                            productOptionToken = incrementItem.productOptionToken!!.toToken(),
                            customizations = customizations,
                            quantityIncrease = incrementItem.quantityIncrease!!,
                            loggingData = UpdateCartClientLoggingData(
                                surface = incrementItem.surface,
                                surfaceVariant = incrementItem.surfaceVariant,
                                productContainerDefinition = incrementItem.productContainerDefinition,
                                surfaceViewId = incrementItem.surfaceViewId,
                                dataFetchIds = incrementItem.dataFetchId,
                                dataFetchCandidateId = incrementItem.dataFetchCandidateId,
                            ),
                        ),
                    )
                }
            }
            return validatedIncrementItems
        }
    }

    data class CustomizationData(
        val productCustomizationToken: Token<PRODUCT_CUSTOMIZATION>,
        val value: String,
        val customizationType: CustomizationType?,
        val fileToken: Token<IMAGE>?,
        val allowedValueToken: Token<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>?,
    ) {
        fun toItemCustomization(): ItemCustomization {
            return ItemCustomization(
                productCustomizationToken = productCustomizationToken.id,
                type = customizationType,
                value_ = value,
                fileToken = fileToken?.id,
                allowedValueToken = allowedValueToken?.id,
            )
        }
    }
}

internal fun ItemCustomization.toCustomizationData(): ValidatedIncrementItem.CustomizationData {
    return ValidatedIncrementItem.CustomizationData(
        productCustomizationToken = productCustomizationToken!!.toToken(),
        value = value_!!,
        customizationType = type,
        fileToken = fileToken?.toToken(),
        allowedValueToken = allowedValueToken?.toToken(),
    )
}

internal fun IncrementItem.CustomizationData.toCustomizationData(): ValidatedIncrementItem.CustomizationData {
    return ValidatedIncrementItem.CustomizationData(
        productCustomizationToken = productCustomizationToken!!.toToken(),
        value = value_!!,
        customizationType = type,
        fileToken = fileToken?.toToken(),
        allowedValueToken = allowedValueToken?.toToken(),
    )
}
