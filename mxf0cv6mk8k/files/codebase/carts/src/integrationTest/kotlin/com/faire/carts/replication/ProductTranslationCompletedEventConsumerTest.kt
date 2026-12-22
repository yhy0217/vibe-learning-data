package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.v2.CartProductLoader
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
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
import com.faire.translator.TranslationCompletedEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.UUID

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
@DisableInjectorCache
internal class ProductTranslationCompletedEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var cartProductLoader: CartProductLoader

    @Inject
    private lateinit var localizationDataWriter: LocalizationDataWriter

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var consumer: ProductTranslationCompletedEventConsumer

    @Test
    fun `a new translation refreshes the cached name without a reload`() {
        val productToken = Token.generate<PRODUCT>()
        val stringId = LocalizableStringIdentifier(UUID.randomUUID())
        val product = testSetupHelper.publishProduct(
            productToken,
            translatedNames = mapOf(LocaleKey.ENGLISH to "crdb-bananas"),
            nameLocalizableStringId = stringId,
        )
        seedDynamoTranslation(productToken, stringId, product.name, LocaleKey.ENGLISH, "bananas")

        // Warms the cache. The consumer only refreshes entries that are already present, so this read is what
        // makes the product eligible for the refresh below.
        assertThat(loadName(product.token, LocaleKey.ENGLISH)).isEqualTo("bananas")

        // Deliberately not seeded into Dynamo: the cached name must come from the event payload, so a reload-based
        // implementation would surface the stale "bananas" here.
        publishTranslationCompleted(productToken, LocaleKey.ENGLISH, "also bananas", stringId, version = 1L)

        assertThat(loadName(product.token, LocaleKey.ENGLISH)).isEqualTo("also bananas")
    }

    /**
     * The counterpart to `a new translation refreshes the cached name without a reload`. The only difference is the
     * warm-up read: that test reads before publishing, which is what puts the product in the cache. Here there is
     * deliberately no such read, so the consumer finds no entry to refresh.
     */
    @Test
    fun `a translation for an uncached product is not added to the cache`() {
        val productToken = Token.generate<PRODUCT>()
        val stringId = LocalizableStringIdentifier(UUID.randomUUID())
        val product = testSetupHelper.publishProduct(
            productToken,
            translatedNames = mapOf(LocaleKey.FRENCH to "crdb-french"),
            nameLocalizableStringId = stringId,
        )
        seedDynamoTranslation(productToken, stringId, product.name, LocaleKey.FRENCH, "dynamo-french")

        // We specifically skip reading here to ensure the cache is cold.

        publishTranslationCompleted(productToken, LocaleKey.FRENCH, "event-french", stringId, version = 1L)

        // Serves Dynamo rather than the event payload, which is what a warmed entry would have returned.
        assertThat(loadName(product.token, LocaleKey.FRENCH)).isEqualTo("dynamo-french")
    }

    @Test
    fun `a non-name field does not touch the cached name`() {
        val productToken = Token.generate<PRODUCT>()
        val stringId = LocalizableStringIdentifier(UUID.randomUUID())
        val product = testSetupHelper.publishProduct(
            productToken,
            translatedNames = mapOf(LocaleKey.ENGLISH to "crdb-original"),
            nameLocalizableStringId = stringId,
        )
        seedDynamoTranslation(productToken, stringId, product.name, LocaleKey.ENGLISH, "original")

        assertThat(loadName(product.token, LocaleKey.ENGLISH)).isEqualTo("original")

        testSetupHelper.publish(
            TranslationCompletedEvent(
                rootEntityId = productToken.id,
                field = LocalizableField.PRODUCTS__DESCRIPTION,
                locale = LocaleKey.ENGLISH,
                translatedText = "some description",
                version = 1L,
                localizableStringId = stringId,
            ),
        )

        assertThat(loadName(product.token, LocaleKey.ENGLISH)).isEqualTo("original")
    }

    @Test
    fun `the highest version wins when a batch holds several translations of one name`() {
        val productToken = Token.generate<PRODUCT>()
        val stringId = LocalizableStringIdentifier(UUID.randomUUID())
        val product = testSetupHelper.publishProduct(
            productToken,
            translatedNames = mapOf(LocaleKey.ENGLISH to "crdb-original"),
            nameLocalizableStringId = stringId,
        )
        seedDynamoTranslation(productToken, stringId, product.name, LocaleKey.ENGLISH, "original")

        assertThat(loadName(product.token, LocaleKey.ENGLISH)).isEqualTo("original")

        // Delivered as one batch, newest first, so an implementation that keeps the last event seen would settle on
        // the older text. Ordering across batches is left to the event sharding on rootEntityId.
        consumer.consumeBatch(
            listOf(
                translationCompleted(productToken, LocaleKey.ENGLISH, "newer", stringId, version = 2L),
                translationCompleted(productToken, LocaleKey.ENGLISH, "older", stringId, version = 1L),
            ),
        )

        assertThat(loadName(product.token, LocaleKey.ENGLISH)).isEqualTo("newer")
    }

    @Test
    fun `the later translation wins when a batch holds two at the same version`() {
        val productToken = Token.generate<PRODUCT>()
        val stringId = LocalizableStringIdentifier(UUID.randomUUID())
        val product = testSetupHelper.publishProduct(
            productToken,
            translatedNames = mapOf(LocaleKey.ENGLISH to "crdb-original"),
            nameLocalizableStringId = stringId,
        )
        seedDynamoTranslation(productToken, stringId, product.name, LocaleKey.ENGLISH, "original")

        assertThat(loadName(product.token, LocaleKey.ENGLISH)).isEqualTo("original")

        // The Dynamo write accepts a write at the version already stored, so the same source version can be
        // translated twice and the second text is the one Dynamo holds.
        consumer.consumeBatch(
            listOf(
                translationCompleted(productToken, LocaleKey.ENGLISH, "first", stringId, version = 1L),
                translationCompleted(productToken, LocaleKey.ENGLISH, "second", stringId, version = 1L),
            ),
        )

        assertThat(loadName(product.token, LocaleKey.ENGLISH)).isEqualTo("second")
    }

    private fun loadName(productToken: Token<PRODUCT>, locale: LocaleKey): String {
        return cartProductLoader.loadCartProductsForUpdate(listOf(productToken), locale).values.first().name
    }

    private fun publishTranslationCompleted(
        productToken: Token<PRODUCT>,
        locale: LocaleKey,
        translatedText: String,
        localizableStringIdentifier: LocalizableStringIdentifier,
        version: Long,
    ) {
        testSetupHelper.publish(translationCompleted(productToken, locale, translatedText, localizableStringIdentifier, version))
    }

    private fun translationCompleted(
        productToken: Token<PRODUCT>,
        locale: LocaleKey,
        translatedText: String,
        localizableStringIdentifier: LocalizableStringIdentifier,
        version: Long,
    ): TranslationCompletedEvent {
        return TranslationCompletedEvent(
            rootEntityId = productToken.id,
            field = LocalizableField.PRODUCTS__NAME,
            locale = locale,
            translatedText = translatedText,
            version = version,
            localizableStringId = localizableStringIdentifier,
        )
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
