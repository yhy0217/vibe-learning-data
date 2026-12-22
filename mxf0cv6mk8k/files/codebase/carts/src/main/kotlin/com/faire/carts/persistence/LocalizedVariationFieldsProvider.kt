package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.localization.persistence.LocalizationDataAccessor
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.product.ComposedVariationFields
import com.faire.product.ProductOptionVariation
import com.faire.product.ProductOptionVariationComposer
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The subset of a replicated product option's fields needed to compose its localized display fields.
 *
 * A plain snapshot rather than [DbProductOption] itself: [LocalizedVariationFieldsProvider] reads Dynamo, so
 * it must run outside a transaction, by which point [DbProductOption]'s lazy associations are no longer safe
 * to touch. Callers detach this snapshot from the entity while the session is still open.
 */
internal data class ProductOptionVariationsSnapshot(
    val token: Token<PRODUCT_OPTION>,
    val productToken: Token<PRODUCT>,
    val variations: List<ProductOptionVariation>,
)

/**
 * Composes localized `styleName` / `styleGroupName` for replicated product options from their variation rows
 * plus translations resolved out of Dynamo. A value the translation store does not hold keeps its source text.
 *
 * The composition rule itself lives in [ProductOptionVariationComposer] so catalogs and carts share one
 * implementation rather than carts holding a second copy of catalogs' naming logic.
 *
 * Reads Dynamo, so every call must happen outside a transaction — [TransactionCheckDynamoWrapper] throws
 * otherwise.
 */
@Singleton
@TagProductArea(ProductArea.CART)
internal class LocalizedVariationFieldsProvider @Inject constructor(
    private val localizationDataAccessor: LocalizationDataAccessor,
) {
    fun getComposedFields(
        productOptions: Collection<ProductOptionVariationsSnapshot>,
        localeKey: LocaleKey,
    ): Map<Token<PRODUCT_OPTION>, ComposedVariationFields> {
        if (productOptions.isEmpty()) {
            return mapOf()
        }

        val translationMapsByProductToken = localizationDataAccessor.getTranslationMaps(
            rootEntityIds = productOptions.mapToSet { it.productToken.id },
            locale = localeKey,
        )

        return productOptions.associate { productOption ->
            val rootEntityId = productOption.productToken.id
            val translations = translationMapsByProductToken[rootEntityId] ?: mapOf()
            val variations = productOption.variations

            val translationByStringId = variations
                .mapNotNull { it.valueLocalizableStringId }
                .associateWith { identifier ->
                    translations[
                        LocalizableStringId(
                            rootEntityId = rootEntityId,
                            field = LocalizableField.PRODUCT_VARIATION_MAP_ENTRY_VALUES__VALUE,
                            stringId = identifier.value,
                        ),
                    ]?.text
                }

            productOption.token to ProductOptionVariationComposer.compose(
                variations = variations,
                resolveTranslation = translationByStringId::get,
            )
        }
    }
}
