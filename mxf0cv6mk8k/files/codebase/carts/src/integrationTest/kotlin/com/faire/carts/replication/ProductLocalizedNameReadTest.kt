package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.v2.CartProductLoader
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.localization.persistence.LocalizationDataAccessor
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.TranslationSource
import com.faire.test.DisableInjectorCache
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test
import java.util.UUID

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
@DisableInjectorCache
internal class ProductLocalizedNameReadTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var cartProductLoader: CartProductLoader

    @Inject
    private lateinit var localizationDataWriter: LocalizationDataWriter

    @Inject
    private lateinit var localizationDataAccessor: LocalizationDataAccessor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `read from Dynamo when product has stringId and Dynamo has locale row`() {
        val productToken = Token.generate<PRODUCT>()
        val stringId = LocalizableStringIdentifier(UUID.randomUUID())
        val product = testSetupHelper.publishProduct(
            productToken,
            nameLocalizableStringId = stringId,
        )
        testSetupHelper.publishProductLocalizedData(
            localeKey = LocaleKey.FRENCH,
            productToken = productToken,
            brandToken = product.brandToken,
            name = "crdb-french",
        )

        val dynamoTranslatedText = "dynamo-french"
        seedDynamoTranslation(productToken, stringId, product.name, LocaleKey.FRENCH, dynamoTranslatedText)

        val name = cartProductLoader.loadCartProductsForUpdate(listOf(product.token), LocaleKey.FRENCH).values.first().name
        assertThat(name).isEqualTo(dynamoTranslatedText)
    }

    @Test
    fun `fall back to untranslated name when stringId is null`() {
        val productToken = Token.generate<PRODUCT>()
        val product = testSetupHelper.publishProduct(productToken)
        testSetupHelper.publishProductLocalizedData(
            localeKey = LocaleKey.FRENCH,
            productToken = productToken,
            brandToken = product.brandToken,
            name = "crdb-french",
        )

        val name = cartProductLoader.loadCartProductsForUpdate(listOf(product.token), LocaleKey.FRENCH).values.first().name
        assertThat(name).isEqualTo(product.name)
    }

    @Test
    fun `fall back to untranslated name when product has stringId but Dynamo has no locale row`() {
        val productToken = Token.generate<PRODUCT>()
        val stringId = LocalizableStringIdentifier(UUID.randomUUID())
        val product = testSetupHelper.publishProduct(
            productToken,
            nameLocalizableStringId = stringId,
        )
        testSetupHelper.publishProductLocalizedData(
            localeKey = LocaleKey.FRENCH,
            productToken = productToken,
            brandToken = product.brandToken,
            name = "crdb-french",
        )

        val name = cartProductLoader.loadCartProductsForUpdate(listOf(product.token), LocaleKey.FRENCH).values.first().name
        assertThat(name).isEqualTo(product.name)
    }

    @Test
    fun `read the name out of an already cached translation map`() {
        val productToken = Token.generate<PRODUCT>()
        val stringId = LocalizableStringIdentifier(UUID.randomUUID())
        val product = testSetupHelper.publishProduct(
            productToken,
            nameLocalizableStringId = stringId,
        )
        testSetupHelper.publishProductLocalizedData(
            localeKey = LocaleKey.FRENCH,
            productToken = productToken,
            brandToken = product.brandToken,
            name = "crdb-french",
        )
        seedDynamoTranslation(productToken, stringId, product.name, LocaleKey.FRENCH, "dynamo-french")

        val map = localizationDataAccessor.getTranslationMaps(setOf(productToken.id), LocaleKey.FRENCH)[productToken.id]
        assertThat(map!![LocalizableStringId(productToken.id, LocalizableField.PRODUCTS__NAME, stringId.value)]!!.text).isEqualTo("dynamo-french")

        val name = cartProductLoader.loadCartProductsForUpdate(listOf(product.token), LocaleKey.FRENCH).values.first().name
        assertThat(name).isEqualTo("dynamo-french")
    }

    @Test
    fun `fall back to untranslated name when the cached translation map holds no name`() {
        val productToken = Token.generate<PRODUCT>()
        val stringId = LocalizableStringIdentifier(UUID.randomUUID())
        val product = testSetupHelper.publishProduct(
            productToken,
            nameLocalizableStringId = stringId,
        )
        testSetupHelper.publishProductLocalizedData(
            localeKey = LocaleKey.FRENCH,
            productToken = productToken,
            brandToken = product.brandToken,
            name = "crdb-french",
        )

        val translationMap = localizationDataAccessor.getTranslationMaps(setOf(productToken.id), LocaleKey.FRENCH)
        assertThat(translationMap).containsExactly(entry(productToken.id, mapOf()))

        val name = cartProductLoader.loadCartProductsForUpdate(listOf(product.token), LocaleKey.FRENCH).values.first().name
        assertThat(name).isEqualTo(product.name)
    }

    private fun seedDynamoTranslation(
        productToken: Token<PRODUCT>,
        stringId: LocalizableStringIdentifier,
        sourceText: String,
        locale: LocaleKey,
        text: String,
    ) {
        localizationDataWriter.createOrUpdateTranslation(
            stringId = LocalizableStringId(productToken.id, LocalizableField.PRODUCTS__NAME, stringId.value),
            sourceText = sourceText,
            sourceLocale = LocaleKey.ENGLISH,
            translation = Translation(
                text = text,
                source = TranslationSource.FAKE,
                locale = locale,
                state = TRANSLATED,
                createdAt = clock.currentInstant(),
                updatedAt = clock.currentInstant(),
            ),
        )
    }
}
