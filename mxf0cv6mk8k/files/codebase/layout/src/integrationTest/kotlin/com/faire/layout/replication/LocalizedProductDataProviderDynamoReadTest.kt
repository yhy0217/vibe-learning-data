package com.faire.layout.replication

import com.faire.catalogs.products.createProductTranslation
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.FailableLocalizationDataAccessor
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.LocalizedProductDataProvider
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.TranslationSource
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import com.faire.test.DisableInjectorCache
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
@DisableInjectorCache
internal class LocalizedProductDataProviderDynamoReadTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var localizedProductDataProvider: LocalizedProductDataProvider

    @Inject
    private lateinit var localizationDataAccessor: FailableLocalizationDataAccessor

    @Inject
    private lateinit var localizationDataWriter: LocalizationDataWriter

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(
            LocalizationSetting.PENDING_LOCALES,
            setOf(LocaleKey.ENGLISH, LocaleKey.ENGLISH_GB, LocaleKey.FRENCH, LocaleKey.GERMAN),
        )
        settingsMutator.writeSingleValue(
            LocalizationSetting.SUPPORTED_LOCALES,
            setOf(LocaleKey.ENGLISH, LocaleKey.FRENCH, LocaleKey.GERMAN),
        )
    }

    @Test
    fun `resolves name and description from dynamo`() {
        val product = seedProduct(crdbName = "crdb-name", crdbDescription = "crdb-description")
        seedDynamoTranslation(product, LocalizableField.PRODUCTS__NAME, LocaleKey.FRENCH, "dynamo-name")
        seedDynamoTranslation(
            product,
            LocalizableField.PRODUCTS__DESCRIPTION,
            LocaleKey.FRENCH,
            "dynamo-description",
        )

        val localizedData = loadFrench(product)

        assertThat(localizedData?.name).isEqualTo("dynamo-name")
        assertThat(localizedData?.description).isEqualTo("dynamo-description")
    }

    @Test
    fun `falls back to crdb when dynamo has no translation`() {
        val product = seedProduct(crdbName = "crdb-name", crdbDescription = "crdb-description")

        val localizedData = loadFrench(product)

        assertThat(localizedData?.name).isEqualTo("crdb-name")
        assertThat(localizedData?.description).isEqualTo("crdb-description")
    }

    @Test
    fun `falls back to crdb when the product has no string id`() {
        val product = seedProduct(
            crdbName = "crdb-name",
            crdbDescription = "crdb-description",
            withStringIds = false,
        )

        assertThat(loadFrench(product)?.name).isEqualTo("crdb-name")
    }

    @Test
    fun `falls back to the english dynamo translation when the locale is missing`() {
        val product = seedProduct(crdbName = "crdb-name", crdbDescription = "crdb-description")
        seedDynamoTranslation(product, LocalizableField.PRODUCTS__NAME, LocaleKey.ENGLISH, "dynamo-english-name")

        assertThat(loadFrench(product)?.name).isEqualTo("dynamo-english-name")
    }

    @Test
    fun `takes the crdb description when only the name is translated in dynamo`() {
        val product = seedProduct(crdbName = "crdb-name", crdbDescription = "crdb-description")
        seedDynamoTranslation(product, LocalizableField.PRODUCTS__NAME, LocaleKey.FRENCH, "dynamo-name")

        val localizedData = loadFrench(product)

        assertThat(localizedData?.name).isEqualTo("dynamo-name")
        assertThat(localizedData?.description).isEqualTo("crdb-description")
    }

    @Test
    fun `returns a null description when neither dynamo nor crdb has one`() {
        val product = seedProduct(
            crdbName = "crdb-name",
            crdbDescription = "crdb-description",
            withCrdbLocalizedData = false,
        )
        seedDynamoTranslation(product, LocalizableField.PRODUCTS__NAME, LocaleKey.FRENCH, "dynamo-name")

        val localizedData = loadFrench(product)

        // Post-cutover shape: the name is served as soon as it is translated, and callers substitute the
        // non-localized description until its own translation lands.
        assertThat(localizedData?.name).isEqualTo("dynamo-name")
        assertThat(localizedData?.description).isNull()
    }

    @Test
    fun `a dynamo failure falls back to crdb instead of failing the read`() {
        val product = seedProduct(crdbName = "crdb-name", crdbDescription = "crdb-description")
        seedDynamoTranslation(product, LocalizableField.PRODUCTS__NAME, LocaleKey.FRENCH, "dynamo-name")
        localizationDataAccessor.failGetTranslationsForLocales = true

        val localizedData = loadFrench(product)

        assertThat(localizedData?.name).isEqualTo("crdb-name")
        assertThat(localizedData?.description).isEqualTo("crdb-description")
    }

    @Test
    fun `a dynamo failure leaves a product with no crdb row unresolved`() {
        val product = seedProduct(
            crdbName = "crdb-name",
            crdbDescription = "crdb-description",
            withCrdbLocalizedData = false,
        )
        localizationDataAccessor.failGetTranslationsForLocales = true

        // Callers fall back to the untranslated source text for products absent from the result.
        assertThat(loadFrench(product)).isNull()
    }

    @Test
    fun `resolves dynamo and crdb products in the same batch`() {
        val dynamoProduct = seedProduct(crdbName = "crdb-dynamo-product", crdbDescription = "d")
        seedDynamoTranslation(dynamoProduct, LocalizableField.PRODUCTS__NAME, LocaleKey.FRENCH, "dynamo-name")
        val crdbProduct = seedProduct(crdbName = "crdb-only-product", crdbDescription = "d", withStringIds = false)

        val localizedData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(dynamoProduct.productToken, crdbProduct.productToken),
            localeKey = LocaleKey.FRENCH,
        )

        assertThat(localizedData[dynamoProduct.productToken]?.name).isEqualTo("dynamo-name")
        assertThat(localizedData[crdbProduct.productToken]?.name).isEqualTo("crdb-only-product")
    }

    @Test
    fun `fetchOriginalLocaleKeys returns the locale of each field's brand-written translation`() {
        val product = seedProduct(crdbName = "crdb-name", crdbDescription = "crdb-description")
        seedDynamoTranslation(product, LocalizableField.PRODUCTS__NAME, LocaleKey.GERMAN, "dynamo-name")
        seedDynamoTranslation(
            product,
            LocalizableField.PRODUCTS__NAME,
            LocaleKey.FRENCH,
            "dynamo-name",
            source = TranslationSource.USER,
        )
        seedDynamoTranslation(
            product,
            LocalizableField.PRODUCTS__DESCRIPTION,
            LocaleKey.GERMAN,
            "dynamo-description",
            source = TranslationSource.USER,
        )

        assertThat(fetchOriginalLocaleKeys(product)).isEqualTo(
            LocalizedProductDataProvider.OriginalLocaleKeys(name = LocaleKey.FRENCH, description = LocaleKey.GERMAN),
        )
    }

    @Test
    fun `fetchOriginalLocaleKeys omits a product without a brand-written translation`() {
        val product = seedProduct(crdbName = "crdb-name", crdbDescription = "crdb-description")
        seedDynamoTranslation(product, LocalizableField.PRODUCTS__NAME, LocaleKey.FRENCH, "dynamo-name")

        assertThat(fetchOriginalLocaleKeys(product)).isNull()
    }

    @Test
    fun `fetchOriginalLocaleKeys omits a product when the dynamo read fails`() {
        val product = seedProduct(crdbName = "crdb-name", crdbDescription = "crdb-description")
        seedDynamoTranslation(
            product,
            LocalizableField.PRODUCTS__NAME,
            LocaleKey.FRENCH,
            "dynamo-name",
            source = TranslationSource.USER,
        )
        localizationDataAccessor.failGetTranslationsForLocales = true

        assertThat(fetchOriginalLocaleKeys(product)).isNull()
    }

    @Test
    fun `fetchOriginalLocaleKeys omits a product without string ids`() {
        val product = seedProduct(crdbName = "crdb-name", crdbDescription = "crdb-description", withStringIds = false)

        assertThat(fetchOriginalLocaleKeys(product)).isNull()
    }

    @Test
    fun `fetchOriginalLocaleKeys treats a brand-written translation with empty text as absent`() {
        val product = seedProduct(crdbName = "crdb-name", crdbDescription = "crdb-description")
        seedDynamoTranslation(
            product,
            LocalizableField.PRODUCTS__NAME,
            LocaleKey.FRENCH,
            "",
            source = TranslationSource.USER,
        )

        assertThat(fetchOriginalLocaleKeys(product)).isNull()
    }

    @Test
    fun `fetchOriginalLocaleKeys resolves each product of a batch independently`() {
        val brandWrittenProduct = seedProduct(crdbName = "crdb-name", crdbDescription = "crdb-description")
        seedDynamoTranslation(
            brandWrittenProduct,
            LocalizableField.PRODUCTS__NAME,
            LocaleKey.FRENCH,
            "dynamo-name",
            source = TranslationSource.USER,
        )
        val machineTranslatedProduct = seedProduct(crdbName = "crdb-name", crdbDescription = "crdb-description")
        seedDynamoTranslation(
            machineTranslatedProduct,
            LocalizableField.PRODUCTS__NAME,
            LocaleKey.FRENCH,
            "dynamo-name",
        )

        val originalLocaleKeys = localizedProductDataProvider.fetchOriginalLocaleKeys(
            listOf(brandWrittenProduct.productToken, machineTranslatedProduct.productToken),
        )

        assertThat(originalLocaleKeys).containsExactlyEntriesOf(
            mapOf(
                brandWrittenProduct.productToken to LocalizedProductDataProvider.OriginalLocaleKeys(
                    name = LocaleKey.FRENCH,
                    description = null,
                ),
            ),
        )
    }

    @Test
    fun `fetchOriginalLocaleKeys finds a brand-written translation in a pending locale`() {
        val product = seedProduct(crdbName = "crdb-name", crdbDescription = "crdb-description")
        seedDynamoTranslation(
            product,
            LocalizableField.PRODUCTS__NAME,
            LocaleKey.ENGLISH_GB,
            "dynamo-name",
            source = TranslationSource.USER,
        )

        assertThat(fetchOriginalLocaleKeys(product)).isEqualTo(
            LocalizedProductDataProvider.OriginalLocaleKeys(name = LocaleKey.ENGLISH_GB, description = null),
        )
    }

    @Test
    fun `fetchOriginalLocaleKeys prefers a supported locale when a pending locale is also brand-written`() {
        val product = seedProduct(crdbName = "crdb-name", crdbDescription = "crdb-description")
        seedDynamoTranslation(
            product,
            LocalizableField.PRODUCTS__NAME,
            LocaleKey.ENGLISH_GB,
            "dynamo-name",
            source = TranslationSource.USER,
        )
        seedDynamoTranslation(
            product,
            LocalizableField.PRODUCTS__NAME,
            LocaleKey.FRENCH,
            "dynamo-name",
            source = TranslationSource.USER,
        )

        assertThat(fetchOriginalLocaleKeys(product)?.name).isEqualTo(LocaleKey.FRENCH)
    }

    @Test
    fun `fetchOriginalLocaleKeys is cached until a translation update for the product`() {
        val product = seedProduct(crdbName = "crdb-name", crdbDescription = "crdb-description")
        seedDynamoTranslation(
            product,
            LocalizableField.PRODUCTS__NAME,
            LocaleKey.FRENCH,
            "dynamo-name",
            source = TranslationSource.USER,
        )
        val firstRead = fetchOriginalLocaleKeys(product)
        seedDynamoTranslation(
            product,
            LocalizableField.PRODUCTS__NAME,
            LocaleKey.GERMAN,
            "dynamo-name",
            source = TranslationSource.USER,
        )

        val cachedRead = fetchOriginalLocaleKeys(product)
        localizedProductDataProvider.refreshTranslationsIfCached(
            listOf(
                LocalizedProductDataProvider.TranslationUpdate(
                    productToken = product.productToken,
                    localeKey = LocaleKey.FRENCH,
                    name = "machine-translated-name",
                    description = null,
                ),
            ),
        )
        val refreshedRead = fetchOriginalLocaleKeys(product)

        assertThat(firstRead?.name).isEqualTo(LocaleKey.FRENCH)
        assertThat(cachedRead?.name).isEqualTo(LocaleKey.FRENCH)
        assertThat(refreshedRead?.name).isEqualTo(LocaleKey.GERMAN)
    }

    @Test
    fun `fetchOriginalLocaleKeys caches a product without a brand-written translation until a translation update`() {
        val product = seedProduct(crdbName = "crdb-name", crdbDescription = "crdb-description")
        val firstRead = fetchOriginalLocaleKeys(product)
        seedDynamoTranslation(
            product,
            LocalizableField.PRODUCTS__NAME,
            LocaleKey.FRENCH,
            "dynamo-name",
            source = TranslationSource.USER,
        )

        val cachedRead = fetchOriginalLocaleKeys(product)
        localizedProductDataProvider.refreshTranslationsIfCached(
            listOf(
                LocalizedProductDataProvider.TranslationUpdate(
                    productToken = product.productToken,
                    localeKey = LocaleKey.GERMAN,
                    name = "machine-translated-name",
                    description = null,
                ),
            ),
        )
        val refreshedRead = fetchOriginalLocaleKeys(product)

        assertThat(firstRead).isNull()
        assertThat(cachedRead).isNull()
        assertThat(refreshedRead?.name).isEqualTo(LocaleKey.FRENCH)
    }

    @Test
    fun `batchFetchProductStringTranslations reads every product's strings in one dynamo request`() {
        val firstProduct = seedProduct(crdbName = "crdb-first", crdbDescription = "d")
        val secondProduct = seedProduct(crdbName = "crdb-second", crdbDescription = "d")
        seedDynamoTranslation(firstProduct, LocalizableField.PRODUCTS__NAME, LocaleKey.FRENCH, "premier")
        seedDynamoTranslation(secondProduct, LocalizableField.PRODUCTS__NAME, LocaleKey.FRENCH, "second")
        localizationDataAccessor.reset()

        val translations = localizedProductDataProvider.batchFetchProductStringTranslations(
            stringIdsByProductToken = mapOf(
                firstProduct.productToken to listOf(nameStringId(firstProduct)),
                secondProduct.productToken to listOf(nameStringId(secondProduct)),
            ),
            localeKey = LocaleKey.FRENCH,
        )

        assertThat(translations).isEqualTo(
            mapOf(nameStringId(firstProduct) to "premier", nameStringId(secondProduct) to "second"),
        )
        assertThat(localizationDataAccessor.getTranslationsForLocalesRequests.map { it.stringIds })
            .containsExactly(setOf(nameStringId(firstProduct), nameStringId(secondProduct)))
    }

    @Test
    fun `batchFetchProductStringTranslations falls back to the english translation when the locale is missing`() {
        val product = seedProduct(crdbName = "crdb-name", crdbDescription = "d")
        seedDynamoTranslation(product, LocalizableField.PRODUCTS__NAME, LocaleKey.ENGLISH, "english-name")

        val translations = localizedProductDataProvider.batchFetchProductStringTranslations(
            stringIdsByProductToken = mapOf(product.productToken to listOf(nameStringId(product))),
            localeKey = LocaleKey.FRENCH,
        )

        assertThat(translations).isEqualTo(mapOf(nameStringId(product) to "english-name"))
    }

    @Test
    fun `batchFetchProductStringTranslations returns no translations when the dynamo read fails`() {
        val product = seedProduct(crdbName = "crdb-name", crdbDescription = "d")
        seedDynamoTranslation(product, LocalizableField.PRODUCTS__NAME, LocaleKey.FRENCH, "dynamo-name")
        localizationDataAccessor.failGetTranslationsForLocales = true

        val translations = localizedProductDataProvider.batchFetchProductStringTranslations(
            stringIdsByProductToken = mapOf(product.productToken to listOf(nameStringId(product))),
            localeKey = LocaleKey.FRENCH,
        )

        assertThat(translations).isEmpty()
    }

    private fun nameStringId(product: SeededProduct): LocalizableStringId {
        return LocalizableStringId(product.productToken.id, LocalizableField.PRODUCTS__NAME, product.nameStringId.value)
    }

    private fun fetchOriginalLocaleKeys(product: SeededProduct): LocalizedProductDataProvider.OriginalLocaleKeys? {
        return localizedProductDataProvider.fetchOriginalLocaleKeys(listOf(product.productToken))[product.productToken]
    }

    private fun loadFrench(product: SeededProduct): LocalizedProductDataProvider.LocalizedData? {
        return localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(product.productToken),
            localeKey = LocaleKey.FRENCH,
        )[product.productToken]
    }

    private fun seedProduct(
        crdbName: String,
        crdbDescription: String,
        withStringIds: Boolean = true,
        withCrdbLocalizedData: Boolean = true,
    ): SeededProduct {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(token = brandToken)

        val productToken = Token.generate<PRODUCT>()
        val product = testSetupHelper.createProductForBrand(brandToken, productToken)

        val nameStringId = LocalizableStringIdentifier.generate()
        val descriptionStringId = LocalizableStringIdentifier.generate()
        if (withStringIds) {
            testSetupHelper.updateProduct(productToken) { event ->
                event.copy(
                    nameLocalizableStringId = nameStringId,
                    descriptionLocalizableStringId = descriptionStringId,
                )
            }
        }

        if (withCrdbLocalizedData) {
            testSetupHelper.serviceEventFixture.createProductTranslation(
                localeKey = LocaleKey.FRENCH,
                productToken = productToken,
                brandToken = brandToken,
                nameTranslation = com.faire.localization.Translation(
                    text = crdbName,
                    state = com.faire.localization.Translation.State.TRANSLATED,
                ),
                descriptionTranslation = com.faire.localization.Translation(
                    text = crdbDescription,
                    state = com.faire.localization.Translation.State.TRANSLATED,
                ),
            )
        }

        return SeededProduct(
            productToken = productToken,
            sourceName = product.name,
            nameStringId = nameStringId,
            descriptionStringId = descriptionStringId,
        )
    }

    private fun seedDynamoTranslation(
        product: SeededProduct,
        field: LocalizableField,
        locale: LocaleKey,
        text: String,
        source: TranslationSource = TranslationSource.FAKE,
    ) {
        val stringIdentifier = when (field) {
            LocalizableField.PRODUCTS__DESCRIPTION -> product.descriptionStringId
            else -> product.nameStringId
        }
        localizationDataWriter.createOrUpdateTranslation(
            stringId = LocalizableStringId(product.productToken.id, field, stringIdentifier.value),
            sourceText = product.sourceName,
            sourceLocale = LocaleKey.ENGLISH,
            translation = Translation(
                text = text,
                source = source,
                locale = locale,
                state = TRANSLATED,
                createdAt = clock.currentInstant(),
                updatedAt = clock.currentInstant(),
            ),
        )
    }

    private data class SeededProduct(
        val productToken: Token<PRODUCT>,
        val sourceName: String,
        val nameStringId: LocalizableStringIdentifier,
        val descriptionStringId: LocalizableStringIdentifier,
    )
}
