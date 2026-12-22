package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.protos.withoutLegacySaleStateFields
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.localization.Translation.State
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.updateSingleOption
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductUpdate
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat

private const val ORIGINAL_NAME = "Original name"
private const val ORIGINAL_DESCRIPTION = "Original description"
private const val ORIGINAL_COLOR = "Red"
private const val EDITED_NAME = "Edited name"
private const val EDITED_DESCRIPTION = "Edited description"
private const val EDITED_COLOR = "Crimson"
private const val COLOR = "Color"

internal class StaleDynamoProductFixture @Inject constructor(
    private val productBuilderProvider: Provider<ProductBuilder>,
    private val transactor: Transactor,
    private val clock: Clock,
    private val localizationDataWriter: LocalizationDataWriter,
    private val extractor: LocalizableStringExtractor,
) {
    fun create(brand: BrandEvent): Product {
        val product = productBuilderProvider.get()
            .setName(ORIGINAL_NAME)
            .setDescription(ORIGINAL_DESCRIPTION)
            .addVariations(COLOR, ORIGINAL_COLOR)
            .setLocaleKey(LocaleKey.ENGLISH)
            .build(brand)
        seedSourceRows(product.token!!.toToken())
        return product
    }

    fun editedUpdate(product: Product): BrandProductUpdate {
        return product
            .withoutLegacySaleStateFields()
            .copy(
                name = EDITED_NAME,
                description = EDITED_DESCRIPTION,
                variationMap = product.variationMap?.let { variationMap ->
                    variationMap.copy(
                        entries = variationMap.entries.map { entry ->
                            entry.copy(
                                values = listOf(EDITED_COLOR),
                                entryValues = entry.entryValues.map { it.copy(value_ = EDITED_COLOR) },
                            )
                        },
                    )
                },
            )
            .updateSingleOption { copy(variations = variations.map { it.copy(value_ = EDITED_COLOR) }) }
            .toBrandProductUpdate()
    }

    fun assertEditedText(product: Product) {
        with(product) {
            assertThat(name).isEqualTo(EDITED_NAME)
            assertThat(description).isEqualTo(EDITED_DESCRIPTION)
            assertThat(options.single().variations.map { it.value_ }).containsExactly(EDITED_COLOR)
        }
    }

    fun assertOriginalText(product: Product) {
        with(product) {
            assertThat(name).isEqualTo(ORIGINAL_NAME)
            assertThat(description).isEqualTo(ORIGINAL_DESCRIPTION)
        }
    }

    private fun seedSourceRows(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            for ((stringId, sourceText) in extractor.extract(dbProduct)) {
                localizationDataWriter.createOrUpdateTranslation(
                    stringId = stringId,
                    sourceText = sourceText,
                    sourceLocale = LocaleKey.ENGLISH,
                    translation = Translation(
                        text = sourceText,
                        source = TranslationSource.USER,
                        locale = LocaleKey.ENGLISH,
                        state = State.TRANSLATED,
                        createdAt = clock.currentInstant(),
                        updatedAt = clock.currentInstant(),
                    ),
                )
            }
        }
    }
}
