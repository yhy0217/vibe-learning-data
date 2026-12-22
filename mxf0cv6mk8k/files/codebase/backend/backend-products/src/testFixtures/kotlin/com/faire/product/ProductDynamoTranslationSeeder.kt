package com.faire.product

import com.faire.catalogs.products.updateProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.TranslationWriteResult
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.persistence.getByToken
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant
import kotlin.reflect.KProperty1
import com.faire.core.localization.persistence.Translation as DynamoTranslation

private val TRANSLATED_AT: Instant = Instant.parse("2026-01-01T00:00:00Z")

@Singleton
class ProductDynamoTranslationSeeder @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
    private val localizableStringExtractor: LocalizableStringExtractor,
    private val localizationDataWriter: LocalizationDataWriter,
    private val transactor: Transactor,
) {
    fun seedName(productToken: Token<PRODUCT>, translatedName: String, locale: LocaleKey = LocaleKey.ENGLISH) {
        val stringIdentifier = LocalizableStringIdentifier.generate()
        val product = serviceEventFixture.updateProduct(productToken) {
            it.copy(nameLocalizableStringId = stringIdentifier)
        }
        seedTranslation(
            productToken = productToken,
            sourceProperty = DbBackendProduct::name,
            stringIdentifier = stringIdentifier,
            sourceText = product.name,
            translatedText = translatedName,
            locale = locale,
        )
    }

    fun seedDescription(
        productToken: Token<PRODUCT>,
        translatedDescription: String,
        locale: LocaleKey = LocaleKey.ENGLISH,
    ) {
        val stringIdentifier = LocalizableStringIdentifier.generate()
        val product = serviceEventFixture.updateProduct(productToken) {
            it.copy(descriptionLocalizableStringId = stringIdentifier)
        }
        seedTranslation(
            productToken = productToken,
            sourceProperty = DbBackendProduct::description,
            stringIdentifier = stringIdentifier,
            sourceText = product.description.orEmpty(),
            translatedText = translatedDescription,
            locale = locale,
        )
    }

    fun seedVariationValues(
        productOptionToken: Token<PRODUCT_OPTION>,
        translationsBySourceValue: Map<String, String>,
        locale: LocaleKey = LocaleKey.ENGLISH,
    ) {
        val translations = transactor.callPrimaryReadOnly { session ->
            val productOption = session.getByToken<DbBackendProductOption, PRODUCT_OPTION>(productOptionToken)!!
            productOption.getOrderedVariations().mapNotNull { variation ->
                val entryValue = variation.productVariationMapEntryValue!!
                val translatedText = translationsBySourceValue[entryValue.value] ?: return@mapNotNull null
                val stringId = localizableStringExtractor.getStringId(
                    entity = entryValue,
                    sourceProperty = DbBackendProductVariationMapEntryValue::value,
                )!!
                Triple(stringId, entryValue.value, translatedText)
            }
        }
        for ((stringId, sourceText, translatedText) in translations) {
            seedTranslation(
                stringId = stringId,
                sourceText = sourceText,
                translatedText = translatedText,
                locale = locale,
            )
        }
    }

    private fun seedTranslation(
        productToken: Token<PRODUCT>,
        sourceProperty: KProperty1<DbBackendProduct, *>,
        stringIdentifier: LocalizableStringIdentifier,
        sourceText: String,
        translatedText: String,
        locale: LocaleKey,
    ) {
        val stringId = localizableStringExtractor.getStringId(
            klass = DbBackendProduct::class,
            rootEntityId = productToken.id,
            sourceProperty = sourceProperty,
            stringIdentifier = stringIdentifier,
        )!!
        seedTranslation(
            stringId = stringId,
            sourceText = sourceText,
            translatedText = translatedText,
            locale = locale,
        )
    }

    private fun seedTranslation(
        stringId: LocalizableStringId,
        sourceText: String,
        translatedText: String,
        locale: LocaleKey,
    ) {
        val result = localizationDataWriter.createOrUpdateTranslation(
            stringId = stringId,
            sourceText = sourceText,
            sourceLocale = LocaleKey.ENGLISH,
            translation = DynamoTranslation(
                text = translatedText,
                source = TranslationSource.FAKE,
                locale = locale,
                state = TRANSLATED,
                createdAt = TRANSLATED_AT,
                updatedAt = TRANSLATED_AT,
            ),
        )
        check(result == TranslationWriteResult.SUCCESS) { "Seeding the Dynamo product translation failed: $result" }
    }
}
