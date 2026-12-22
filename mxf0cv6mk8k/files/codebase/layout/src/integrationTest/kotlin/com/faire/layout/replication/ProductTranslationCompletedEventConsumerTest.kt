package com.faire.layout.replication

import com.faire.catalogs.products.createProductTranslation
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.LocalizedProductDataProvider
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import com.faire.test.DisableInjectorCache
import com.faire.translator.TranslationCompletedEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
@DisableInjectorCache
internal class ProductTranslationCompletedEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var localizedProductDataProvider: LocalizedProductDataProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var consumer: ProductTranslationCompletedEventConsumer

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(
            LocalizationSetting.PENDING_LOCALES,
            setOf(LocaleKey.ENGLISH, LocaleKey.ENGLISH_GB, LocaleKey.FRENCH, LocaleKey.GERMAN),
        )
    }

    @Test
    fun `writes the event text over a cached entry`() {
        val product = seedProduct(crdbName = "old-name", crdbDescription = "old-description")
        assertThat(loadFrench(product)?.name).isEqualTo("old-name")

        consumer.consumeBatch(
            listOf(
                translationCompleted(product, LocalizableField.PRODUCTS__NAME, "new-name"),
                translationCompleted(product, LocalizableField.PRODUCTS__DESCRIPTION, "new-description"),
            ),
        )

        val localizedData = loadFrench(product)
        assertThat(localizedData?.name).isEqualTo("new-name")
        assertThat(localizedData?.description).isEqualTo("new-description")
    }

    @Test
    fun `keeps the cached description when only the name is translated`() {
        val product = seedProduct(crdbName = "old-name", crdbDescription = "old-description")
        loadFrench(product)

        consumer.consumeBatch(listOf(translationCompleted(product, LocalizableField.PRODUCTS__NAME, "new-name")))

        val localizedData = loadFrench(product)
        assertThat(localizedData?.name).isEqualTo("new-name")
        assertThat(localizedData?.description).isEqualTo("old-description")
    }

    @Test
    fun `applies the highest version when a batch carries several translations of one string`() {
        val product = seedProduct(crdbName = "old-name", crdbDescription = "old-description")
        loadFrench(product)

        consumer.consumeBatch(
            listOf(
                translationCompleted(product, LocalizableField.PRODUCTS__NAME, "newest-name", version = 3),
                translationCompleted(product, LocalizableField.PRODUCTS__NAME, "stale-name", version = 2),
            ),
        )

        assertThat(loadFrench(product)?.name).isEqualTo("newest-name")
    }

    @Test
    fun `leaves an uncached product uncached`() {
        val product = seedProduct(crdbName = "old-name", crdbDescription = "old-description")

        consumer.consumeBatch(listOf(translationCompleted(product, LocalizableField.PRODUCTS__NAME, "new-name")))

        // The entry was never cached, so the read loads it from the database rather than the event payload.
        assertThat(loadFrench(product)?.name).isEqualTo("old-name")
    }

    @Test
    fun `ignores product fields layout does not cache`() {
        val product = seedProduct(crdbName = "old-name", crdbDescription = "old-description")
        loadFrench(product)

        consumer.consumeBatch(
            listOf(
                translationCompleted(product, LocalizableField.PRODUCTS__SHORT_DESCRIPTION, "new-short-description"),
            ),
        )

        assertThat(loadFrench(product)?.name).isEqualTo("old-name")
    }

    @Test
    fun `refreshes only the locale the event names`() {
        val product = seedProduct(crdbName = "old-name", crdbDescription = "old-description")
        loadFrench(product)

        consumer.consumeBatch(
            listOf(
                translationCompleted(
                    product = product,
                    field = LocalizableField.PRODUCTS__NAME,
                    text = "german-name",
                    locale = LocaleKey.GERMAN,
                ),
            ),
        )

        assertThat(loadFrench(product)?.name).isEqualTo("old-name")
    }

    private fun translationCompleted(
        product: SeededProduct,
        field: LocalizableField,
        text: String,
        locale: LocaleKey = LocaleKey.FRENCH,
        version: Long = 1,
    ): TranslationCompletedEvent {
        val stringIdentifier = when (field) {
            LocalizableField.PRODUCTS__DESCRIPTION -> product.descriptionStringId
            else -> product.nameStringId
        }
        return TranslationCompletedEvent(
            rootEntityId = product.productToken.id,
            field = field,
            locale = locale,
            translatedText = text,
            version = version,
            localizableStringId = stringIdentifier,
        )
    }

    private fun loadFrench(product: SeededProduct): LocalizedProductDataProvider.LocalizedData? {
        return localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(product.productToken),
            localeKey = LocaleKey.FRENCH,
        )[product.productToken]
    }

    private fun seedProduct(crdbName: String, crdbDescription: String): SeededProduct {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(token = brandToken)

        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.createProductForBrand(brandToken, productToken)

        val nameStringId = LocalizableStringIdentifier.generate()
        val descriptionStringId = LocalizableStringIdentifier.generate()
        testSetupHelper.updateProduct(productToken) { event ->
            event.copy(
                nameLocalizableStringId = nameStringId,
                descriptionLocalizableStringId = descriptionStringId,
            )
        }

        // No Dynamo translation is seeded, so a gated-on read still resolves through the CRDB fallback and the
        // cached entry holds the pre-translation text.
        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.FRENCH,
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = Translation(text = crdbName, state = TRANSLATED),
            descriptionTranslation = Translation(text = crdbDescription, state = TRANSLATED),
        )

        return SeededProduct(
            productToken = productToken,
            nameStringId = nameStringId,
            descriptionStringId = descriptionStringId,
        )
    }

    private data class SeededProduct(
        val productToken: Token<PRODUCT>,
        val nameStringId: LocalizableStringIdentifier,
        val descriptionStringId: LocalizableStringIdentifier,
    )
}
