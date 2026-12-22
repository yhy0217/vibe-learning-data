package com.faire.layout.replication

import com.faire.catalogs.products.createProductTranslation
import com.faire.catalogs.products.updateProductTranslation
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbProduct_DbLocalizedDataTable
import com.faire.layout.persistence.LocalizedProductDataProvider
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LocalizedProductDataProviderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var localizedProductDataProvider: LocalizedProductDataProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(
            LocalizationSetting.PENDING_LOCALES,
            setOf(LocaleKey.ENGLISH, LocaleKey.FRENCH, LocaleKey.GERMAN),
        )
        settingsMutator.writeSingleValue(
            LocalizationSetting.SUPPORTED_LOCALES,
            setOf(LocaleKey.ENGLISH, LocaleKey.ENGLISH_GB, LocaleKey.FRENCH, LocaleKey.GERMAN),
        )
    }

    @Test
    fun `cache and invalidation works after consuming translation event`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(token = brandToken)

        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.createProductForBrand(brandToken, productToken)

        // Create initial translation
        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.FRENCH,
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = Translation(text = "Original Name", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(text = "Original Description", state = Translation.State.TRANSLATED),
        )

        // Load data to populate cache
        val cachedData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = LocaleKey.FRENCH,
        )
        assertThat(cachedData[productToken]?.name).isEqualTo("Original Name")

        // Update translation - this should invalidate the cache
        testSetupHelper.serviceEventFixture.updateProductTranslation(
            productToken = productToken,
            localeKey = LocaleKey.FRENCH,
        ) { event ->
            event.copy(
                nameTranslation = Translation(
                    text = "Updated Name",
                    state = Translation.State.TRANSLATED,
                ),
                descriptionTranslation = Translation(
                    text = "Updated Description",
                    state = Translation.State.TRANSLATED,
                ),
            )
        }

        // Load data again - should get updated data from database, not stale cache
        val updatedCachedData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = LocaleKey.FRENCH,
        )
        assertThat(updatedCachedData[productToken]?.name).isEqualTo("Updated Name")
        assertThat(updatedCachedData[productToken]?.description).isEqualTo("Updated Description")
    }

    @Test
    fun `loading localized data for multiple products returns correct data`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(token = brandToken)

        val productToken1 = Token.generate<PRODUCT>()
        val productToken2 = Token.generate<PRODUCT>()
        val productToken3 = Token.generate<PRODUCT>()

        testSetupHelper.createProductForBrand(brandToken, productToken1)
        testSetupHelper.createProductForBrand(brandToken, productToken2)
        testSetupHelper.createProductForBrand(brandToken, productToken3)

        // Create translations for two products only
        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.FRENCH,
            productToken = productToken1,
            brandToken = brandToken,
            nameTranslation = Translation(text = "Produit Un", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(text = "Description Un", state = Translation.State.TRANSLATED),
        )

        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.FRENCH,
            productToken = productToken2,
            brandToken = brandToken,
            nameTranslation = Translation(text = "Produit Deux", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(text = "Description Deux", state = Translation.State.TRANSLATED),
        )

        // Load data for all three products
        val localizedData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken1, productToken2, productToken3),
            localeKey = LocaleKey.FRENCH,
        )

        // Only products with translations should be in the result
        assertThat(localizedData).hasSize(2)
        assertThat(localizedData).containsKeys(productToken1, productToken2)
        assertThat(localizedData).doesNotContainKey(productToken3)

        assertThat(localizedData[productToken1]?.name).isEqualTo("Produit Un")
        assertThat(localizedData[productToken1]?.description).isEqualTo("Description Un")

        assertThat(localizedData[productToken2]?.name).isEqualTo("Produit Deux")
        assertThat(localizedData[productToken2]?.description).isEqualTo("Description Deux")
    }

    @Test
    fun `translation with null description is handled correctly`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(token = brandToken)

        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.createProductForBrand(brandToken, productToken)

        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.GERMAN,
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = Translation(text = "Test Produkt", state = Translation.State.TRANSLATED),
            descriptionTranslation = null,
        )

        transactor.callReplicaReadOnly { session ->
            val dbLocalizedData = session.createYawnCriteria(DbProduct_DbLocalizedDataTable) { localizedData ->
                addEq(localizedData.cid.productToken, productToken)
                addEq(localizedData.cid.localeId, LocaleKey.GERMAN)
            }.uniqueResult()

            assertThat(dbLocalizedData).isNotNull()
            assertThat(dbLocalizedData!!.name).isEqualTo("Test Produkt")
            assertThat(dbLocalizedData.description).isNull()
        }

        val localizedData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = LocaleKey.GERMAN,
        )
        assertThat(localizedData[productToken]?.name).isEqualTo("Test Produkt")
        assertThat(localizedData[productToken]?.description).isNull()
    }

    @Test
    fun `GIBBERISH and STRING_ID fallback to ENGLISH`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(token = brandToken)

        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.createProductForBrand(brandToken, productToken)

        // Create English translation only
        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.ENGLISH,
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = Translation(text = "English Product", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(text = "English Description", state = Translation.State.TRANSLATED),
        )

        // Request with GIBBERISH locale should fallback to ENGLISH
        val gibberishData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = LocaleKey.GIBBERISH,
        )
        assertThat(gibberishData[productToken]?.name).isEqualTo("English Product")
        assertThat(gibberishData[productToken]?.description).isEqualTo("English Description")

        // Request with STRING_ID locale should fallback to ENGLISH
        val stringIdData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = LocaleKey.STRING_ID,
        )
        assertThat(stringIdData[productToken]?.name).isEqualTo("English Product")
        assertThat(stringIdData[productToken]?.description).isEqualTo("English Description")
    }

    @Test
    fun `exact locale match will be retrieved if exists`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(token = brandToken)

        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.createProductForBrand(brandToken, productToken)

        // Create FRENCH_CA translation only
        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.FRENCH_CA,
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = Translation(text = "French_CA Product", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(text = "French_CA Description", state = Translation.State.TRANSLATED),
        )

        // Request with FRENCH_CA should match exact
        val englishGbData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = LocaleKey.FRENCH_CA,
        )
        assertThat(englishGbData[productToken]?.name).isEqualTo("French_CA Product")
        assertThat(englishGbData[productToken]?.description).isEqualTo("French_CA Description")
    }

    @Test
    fun `en_GB falls back to en`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(token = brandToken)

        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.createProductForBrand(brandToken, productToken)

        // Create English translation only (without GB country)
        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.ENGLISH,
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = Translation(text = "English Product", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(text = "English Description", state = Translation.State.TRANSLATED),
        )

        // Request with ENGLISH_GB should fallback to ENGLISH
        val englishGbData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = LocaleKey.ENGLISH_GB,
        )
        assertThat(englishGbData[productToken]?.name).isEqualTo("English Product")
        assertThat(englishGbData[productToken]?.description).isEqualTo("English Description")
    }

    @Test
    fun `locale not in pending locales falls back to ENGLISH`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(token = brandToken)

        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.createProductForBrand(brandToken, productToken)

        // Create English translation only
        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.ENGLISH,
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = Translation(text = "English Product", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(text = "English Description", state = Translation.State.TRANSLATED),
        )

        // Request with ITALIAN should fallback to ENGLISH since Italian is not in pending locales
        val italianData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = LocaleKey.ITALIAN,
        )
        assertThat(italianData[productToken]?.name).isEqualTo("English Product")
        assertThat(italianData[productToken]?.description).isEqualTo("English Description")
    }

    @Test
    fun `fallbackToEnglish false does not fall back to ENGLISH when locale not in pending locales`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(token = brandToken)

        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.createProductForBrand(brandToken, productToken)

        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.ENGLISH,
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = Translation(text = "English Product", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(text = "English Description", state = Translation.State.TRANSLATED),
        )

        val italianData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = LocaleKey.ITALIAN,
            fallbackToEnglish = false,
        )

        assertThat(italianData).doesNotContainKey(productToken)
    }

    @Test
    fun `fallbackToEnglish false broadens fr-CA to fr when french translation exists`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(token = brandToken)

        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.createProductForBrand(brandToken, productToken)

        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.FRENCH,
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = Translation(text = "French Product", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(text = "French Description", state = Translation.State.TRANSLATED),
        )

        val frenchData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = LocaleKey.FRENCH_CA,
            fallbackToEnglish = false,
        )

        assertThat(frenchData[productToken]?.name).isEqualTo("French Product")
        assertThat(frenchData[productToken]?.description).isEqualTo("French Description")
    }

    @Test
    fun `broadening follows a PENDING_LOCALES change made after startup`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(token = brandToken)

        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.createProductForBrand(brandToken, productToken)

        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.FRENCH,
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = Translation(text = "French Product", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(text = "French Description", state = Translation.State.TRANSLATED),
        )

        settingsMutator.writeSingleValue(
            LocalizationSetting.PENDING_LOCALES,
            setOf(LocaleKey.ENGLISH, LocaleKey.GERMAN),
        )

        val frenchData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = LocaleKey.FRENCH_CA,
            fallbackToEnglish = false,
        )

        assertThat(frenchData).doesNotContainKey(productToken)
    }

    @Test
    fun `FRENCH_CA will fallback to FRENCH when available`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(token = brandToken)

        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.createProductForBrand(brandToken, productToken)

        // Create English and French translations
        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.ENGLISH,
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = Translation(text = "English Product", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(text = "English Description", state = Translation.State.TRANSLATED),
        )
        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.FRENCH,
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = Translation(text = "French Product", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(text = "French Description", state = Translation.State.TRANSLATED),
        )

        // Request with FRENCH_CA which will fallback to FRENCH
        val frenchData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = LocaleKey.FRENCH_CA,
        )
        assertThat(frenchData[productToken]?.name).isEqualTo("French Product")
        assertThat(frenchData[productToken]?.description).isEqualTo("French Description")
    }

    @Test
    fun `fallback to ENGLISH if fallback to broadened locales doesn't exists`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(token = brandToken)

        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.createProductForBrand(brandToken, productToken)

        // Create English translation only
        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.ENGLISH,
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = Translation(text = "English Product", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(text = "English Description", state = Translation.State.TRANSLATED),
        )

        // Request with FRENCH_CA which will fallback to FRENCH and then fallback to ENGLISH
        val frenchData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = LocaleKey.FRENCH_CA,
        )
        assertThat(frenchData[productToken]?.name).isEqualTo("English Product")
        assertThat(frenchData[productToken]?.description).isEqualTo("English Description")
    }

    @Test
    fun `one product has exact match while another uses fallback`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(token = brandToken)

        val productToken1 = Token.generate<PRODUCT>()
        val productToken2 = Token.generate<PRODUCT>()
        testSetupHelper.createProductForBrand(brandToken, productToken1)
        testSetupHelper.createProductForBrand(brandToken, productToken2)

        // Create en_GB and en translation for product1
        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.ENGLISH_GB,
            productToken = productToken1,
            brandToken = brandToken,
            nameTranslation = Translation(text = "Product 1 GB", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(text = "Description 1 GB", state = Translation.State.TRANSLATED),
        )
        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.ENGLISH,
            productToken = productToken1,
            brandToken = brandToken,
            nameTranslation = Translation(text = "Product 1 EN", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(text = "Description 1 EN", state = Translation.State.TRANSLATED),
        )

        // Create only en translation for product2 (no en_GB)
        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.ENGLISH,
            productToken = productToken2,
            brandToken = brandToken,
            nameTranslation = Translation(text = "Product 2 EN", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(text = "Description 2 EN", state = Translation.State.TRANSLATED),
        )

        // Request both products with en_GB
        val localizedData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken1, productToken2),
            localeKey = LocaleKey.ENGLISH_GB,
        )

        // Product 1 should get exact en_GB match
        assertThat(localizedData[productToken1]?.name).isEqualTo("Product 1 GB")
        assertThat(localizedData[productToken1]?.description).isEqualTo("Description 1 GB")

        // Product 2 should fallback to en
        assertThat(localizedData[productToken2]?.name).isEqualTo("Product 2 EN")
        assertThat(localizedData[productToken2]?.description).isEqualTo("Description 2 EN")
    }

    @Test
    fun `updating en refreshes an en_GB entry that fell back to en`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(token = brandToken)

        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.createProductForBrand(brandToken, productToken)

        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.ENGLISH,
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = Translation(text = "Blue Vase", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(text = "A blue vase", state = Translation.State.TRANSLATED),
        )

        val cachedData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = LocaleKey.ENGLISH_GB,
        )
        assertThat(cachedData[productToken]?.name).isEqualTo("Blue Vase")

        testSetupHelper.serviceEventFixture.updateProductTranslation(
            productToken = productToken,
            localeKey = LocaleKey.ENGLISH,
        ) { event ->
            event.copy(
                nameTranslation = Translation(text = "Navy Vase", state = Translation.State.TRANSLATED),
                descriptionTranslation = Translation(text = "A navy vase", state = Translation.State.TRANSLATED),
            )
        }

        val updatedData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = LocaleKey.ENGLISH_GB,
        )
        assertThat(updatedData[productToken]?.name).isEqualTo("Navy Vase")
        assertThat(updatedData[productToken]?.description).isEqualTo("A navy vase")
    }

    @Test
    fun `updating en refreshes an en_GB entry with fallbackToEnglish false`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(token = brandToken)

        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.createProductForBrand(brandToken, productToken)

        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.ENGLISH,
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = Translation(text = "Blue Vase", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(text = "A blue vase", state = Translation.State.TRANSLATED),
        )

        val cachedData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = LocaleKey.ENGLISH_GB,
            fallbackToEnglish = false,
        )
        assertThat(cachedData[productToken]?.name).isEqualTo("Blue Vase")

        testSetupHelper.serviceEventFixture.updateProductTranslation(
            productToken = productToken,
            localeKey = LocaleKey.ENGLISH,
        ) { event ->
            event.copy(
                nameTranslation = Translation(text = "Navy Vase", state = Translation.State.TRANSLATED),
                descriptionTranslation = Translation(text = "A navy vase", state = Translation.State.TRANSLATED),
            )
        }

        val updatedData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = LocaleKey.ENGLISH_GB,
            fallbackToEnglish = false,
        )
        assertThat(updatedData[productToken]?.name).isEqualTo("Navy Vase")
        assertThat(updatedData[productToken]?.description).isEqualTo("A navy vase")
    }

    @Test
    fun `updating en refreshes a cached fr fallback after fr leaves PENDING_LOCALES`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(token = brandToken)

        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.createProductForBrand(brandToken, productToken)

        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.ENGLISH,
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = Translation(text = "Blue Vase", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(text = "A blue vase", state = Translation.State.TRANSLATED),
        )

        settingsMutator.writeSingleValue(
            LocalizationSetting.PENDING_LOCALES,
            setOf(LocaleKey.ENGLISH, LocaleKey.GERMAN),
        )

        val cachedData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = LocaleKey.FRENCH,
        )
        assertThat(cachedData[productToken]?.name).isEqualTo("Blue Vase")

        testSetupHelper.serviceEventFixture.updateProductTranslation(
            productToken = productToken,
            localeKey = LocaleKey.ENGLISH,
        ) { event ->
            event.copy(
                nameTranslation = Translation(text = "Navy Vase", state = Translation.State.TRANSLATED),
                descriptionTranslation = Translation(text = "A navy vase", state = Translation.State.TRANSLATED),
            )
        }

        val updatedData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = LocaleKey.FRENCH,
        )
        assertThat(updatedData[productToken]?.name).isEqualTo("Navy Vase")
        assertThat(updatedData[productToken]?.description).isEqualTo("A navy vase")
    }

    @Test
    fun `updating a locale outside supported locales still invalidates its own entry`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(token = brandToken)

        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.createProductForBrand(brandToken, productToken)

        testSetupHelper.serviceEventFixture.createProductTranslation(
            localeKey = LocaleKey.ITALIAN,
            productToken = productToken,
            brandToken = brandToken,
            nameTranslation = Translation(text = "Vaso Blu", state = Translation.State.TRANSLATED),
            descriptionTranslation = Translation(text = "Un vaso blu", state = Translation.State.TRANSLATED),
        )

        val cachedData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = LocaleKey.ITALIAN,
        )
        assertThat(cachedData[productToken]?.name).isEqualTo("Vaso Blu")

        testSetupHelper.serviceEventFixture.updateProductTranslation(
            productToken = productToken,
            localeKey = LocaleKey.ITALIAN,
        ) { event ->
            event.copy(
                nameTranslation = Translation(text = "Vaso Navy", state = Translation.State.TRANSLATED),
                descriptionTranslation = Translation(text = "Un vaso navy", state = Translation.State.TRANSLATED),
            )
        }

        val updatedData = localizedProductDataProvider.getLocalizedData(
            productTokens = listOf(productToken),
            localeKey = LocaleKey.ITALIAN,
        )
        assertThat(updatedData[productToken]?.name).isEqualTo("Vaso Navy")
        assertThat(updatedData[productToken]?.description).isEqualTo("Un vaso navy")
    }
}
