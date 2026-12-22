package com.faire.catalogs.localization

import com.faire.brand.upsertBrandCatalogLocaleKey
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_MACHINE_TRANSLATED_ENGLISH_FIELD_UPDATE_FROM_TRANSLATOR_EVENT_260717
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.faire.translator.TranslationCompletedEvent
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val TRANSLATION_COMPLETED_EVENT by eventIdentifier<String, TranslationCompletedEvent>()

private const val ORIGINAL_NAME = "Bougie de soja"
private const val ORIGINAL_DESCRIPTION = "Une bougie de soja coulee a la main."
private const val EXISTING_MACHINE_TRANSLATED_NAME = "Existing machine translated name"
private const val EXISTING_MACHINE_TRANSLATED_DESCRIPTION = "Existing machine translated description"

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsMachineTranslatedFieldFromTranslatorEventTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var localizationDataWriter: LocalizationDataWriter

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(
            setting = LocalizationSetting.SUPPORTED_LOCALES,
            value = setOf(LocaleKey.ENGLISH, LocaleKey.FRENCH),
        )
        brand = brandBuilderProvider.get().build()
        serviceEventFixture.upsertBrandCatalogLocaleKey(brand.token, LocaleKey.ENGLISH, active = true)
        serviceEventFixture.upsertBrandCatalogLocaleKey(brand.token, LocaleKey.FRENCH, active = true)
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `writes eligible English name and description translations`() {
        val productToken = buildProductWithExistingMachineTranslatedEnglishFields()
        val translatedName = "Translated English product name ".repeat(12)
        val nameTranslationId = getLocalizableStringId(
            productToken,
            LocalizableField.PRODUCTS__NAME,
        )
        val descriptionTranslationId = getLocalizableStringId(
            productToken,
            LocalizableField.PRODUCTS__DESCRIPTION,
        )

        val nameVersion = localizationDataWriter.getUserSourceTranslation(nameTranslationId)!!.version!!
        val descriptionVersion = localizationDataWriter.getUserSourceTranslation(descriptionTranslationId)!!.version!!

        publishTranslationCompletedEvent(
            productToken = productToken,
            field = LocalizableField.PRODUCTS__NAME,
            locale = LocaleKey.ENGLISH,
            translatedText = translatedName,
            version = nameVersion,
            stringId = LocalizableStringIdentifier(nameTranslationId.stringId),
        )
        publishTranslationCompletedEvent(
            productToken = productToken,
            field = LocalizableField.PRODUCTS__DESCRIPTION,
            locale = LocaleKey.ENGLISH,
            translatedText = "A hand-poured soy candle.",
            version = descriptionVersion,
            stringId = LocalizableStringIdentifier(descriptionTranslationId.stringId),
        )

        assertMachineTranslatedEnglishFields(
            productToken = productToken,
            expectedName = translatedName.take(255),
            expectedDescription = "A hand-poured soy candle.",
        )
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `ignores non-English translations`() {
        val productToken = buildProductWithExistingMachineTranslatedEnglishFields()
        val nameTranslationId = getLocalizableStringId(
            productToken,
            LocalizableField.PRODUCTS__NAME,
        )

        publishTranslationCompletedEvent(
            productToken = productToken,
            field = LocalizableField.PRODUCTS__NAME,
            locale = LocaleKey.FRENCH,
            translatedText = "Ignored translated name",
            version = localizationDataWriter.getUserSourceTranslation(nameTranslationId)!!.version!!,
            stringId = LocalizableStringIdentifier(nameTranslationId.stringId),
        )

        assertMachineTranslatedEnglishFields(
            productToken = productToken,
            expectedName = EXISTING_MACHINE_TRANSLATED_NAME,
            expectedDescription = EXISTING_MACHINE_TRANSLATED_DESCRIPTION,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `ignores unsupported fields`() {
        val productToken = buildProductWithExistingMachineTranslatedEnglishFields()
        val shortDescriptionTranslationId = getLocalizableStringId(
            productToken,
            LocalizableField.PRODUCTS__SHORT_DESCRIPTION,
        )

        publishTranslationCompletedEvent(
            productToken = productToken,
            field = LocalizableField.PRODUCTS__SHORT_DESCRIPTION,
            locale = LocaleKey.ENGLISH,
            translatedText = "Ignored short description",
            version = 1L,
            stringId = LocalizableStringIdentifier(shortDescriptionTranslationId.stringId),
        )

        assertMachineTranslatedEnglishFields(
            productToken = productToken,
            expectedName = EXISTING_MACHINE_TRANSLATED_NAME,
            expectedDescription = EXISTING_MACHINE_TRANSLATED_DESCRIPTION,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `does not write when setting is disabled`() {
        val productToken = buildProductWithExistingMachineTranslatedEnglishFields()
        settingsMutator.writeSingleValue(
            ENABLE_MACHINE_TRANSLATED_ENGLISH_FIELD_UPDATE_FROM_TRANSLATOR_EVENT_260717,
            false,
        )
        val descriptionTranslationId = getLocalizableStringId(
            productToken,
            LocalizableField.PRODUCTS__DESCRIPTION,
        )

        publishTranslationCompletedEvent(
            productToken = productToken,
            field = LocalizableField.PRODUCTS__DESCRIPTION,
            locale = LocaleKey.ENGLISH,
            translatedText = "Ignored translated description",
            version = localizationDataWriter.getUserSourceTranslation(descriptionTranslationId)!!.version!!,
            stringId = LocalizableStringIdentifier(descriptionTranslationId.stringId),
        )

        assertMachineTranslatedEnglishFields(
            productToken = productToken,
            expectedName = EXISTING_MACHINE_TRANSLATED_NAME,
            expectedDescription = EXISTING_MACHINE_TRANSLATED_DESCRIPTION,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [TRANSLATIONS])
    fun `does not write stale source translation versions`() {
        val productToken = buildProductWithExistingMachineTranslatedEnglishFields()
        val descriptionTranslationId = getLocalizableStringId(
            productToken,
            LocalizableField.PRODUCTS__DESCRIPTION,
        )
        val staleVersion = localizationDataWriter.getUserSourceTranslation(descriptionTranslationId)!!.version!!
        writeUserSourceTranslation(
            productToken = productToken,
            field = LocalizableField.PRODUCTS__DESCRIPTION,
            text = "Une nouvelle description.",
            version = staleVersion + 1,
        )

        publishTranslationCompletedEvent(
            productToken = productToken,
            field = LocalizableField.PRODUCTS__DESCRIPTION,
            locale = LocaleKey.ENGLISH,
            translatedText = "Stale translated description",
            version = staleVersion,
            stringId = LocalizableStringIdentifier(descriptionTranslationId.stringId),
        )

        assertMachineTranslatedEnglishFields(
            productToken = productToken,
            expectedName = EXISTING_MACHINE_TRANSLATED_NAME,
            expectedDescription = EXISTING_MACHINE_TRANSLATED_DESCRIPTION,
        )
    }

    private fun buildProductWithExistingMachineTranslatedEnglishFields(): Token<PRODUCT> {
        val product = productBuilderProvider.get()
            .setName(ORIGINAL_NAME)
            .setDescription(ORIGINAL_DESCRIPTION)
            .setLocaleKey(LocaleKey.FRENCH)
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        runPendingTranslationJobs()
        writeUserSourceTranslations(productToken)
        setMachineTranslatedEnglishFields(productToken)
        settingsMutator.override(
            productToken,
            ENABLE_MACHINE_TRANSLATED_ENGLISH_FIELD_UPDATE_FROM_TRANSLATOR_EVENT_260717,
            "enabled",
        )
        return productToken
    }

    private fun setMachineTranslatedEnglishFields(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            dbProduct.machineTranslatedEnglishName = EXISTING_MACHINE_TRANSLATED_NAME
            dbProduct.machineTranslatedEnglishDescription = EXISTING_MACHINE_TRANSLATED_DESCRIPTION
            session.update(dbProduct)
        }
    }

    private fun publishTranslationCompletedEvent(
        productToken: Token<PRODUCT>,
        field: LocalizableField,
        stringId: LocalizableStringIdentifier,
        locale: LocaleKey,
        translatedText: String,
        version: Long,
    ) {
        serviceEventFixture.createEvent(TRANSLATION_COMPLETED_EVENT, productToken.id) {
            TranslationCompletedEvent(
                rootEntityId = productToken.id,
                field = field,
                locale = locale,
                translatedText = translatedText,
                version = version,
                localizableStringId = stringId,
            )
        }
    }

    private fun assertMachineTranslatedEnglishFields(
        productToken: Token<PRODUCT>,
        expectedName: String,
        expectedDescription: String,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            with(dbProduct) {
                assertThat(machineTranslatedEnglishName).isEqualTo(expectedName)
                assertThat(machineTranslatedEnglishDescription).isEqualTo(expectedDescription)
            }
        }
    }

    private fun writeUserSourceTranslations(productToken: Token<PRODUCT>) {
        writeUserSourceTranslation(
            productToken = productToken,
            field = LocalizableField.PRODUCTS__NAME,
            text = ORIGINAL_NAME,
            version = 1L,
        )
        writeUserSourceTranslation(
            productToken = productToken,
            field = LocalizableField.PRODUCTS__DESCRIPTION,
            text = ORIGINAL_DESCRIPTION,
            version = 1L,
        )
    }

    private fun writeUserSourceTranslation(
        productToken: Token<PRODUCT>,
        field: LocalizableField,
        text: String,
        version: Long,
    ) {
        val localizableStringId = getLocalizableStringId(productToken, field)
        localizationDataWriter.createOrUpdateTranslation(
            stringId = localizableStringId,
            sourceText = text,
            sourceLocale = LocaleKey.FRENCH,
            translation = Translation(
                text = text,
                source = TranslationSource.USER,
                locale = LocaleKey.FRENCH,
                state = TRANSLATED,
                version = version,
            ),
        )
    }

    private fun getLocalizableStringId(
        productToken: Token<PRODUCT>,
        field: LocalizableField,
    ): LocalizableStringId {
        return transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val stringId = when (field) {
                LocalizableField.PRODUCTS__NAME -> dbProduct.nameLocalizableStringId
                LocalizableField.PRODUCTS__DESCRIPTION -> dbProduct.descriptionLocalizableStringId
                LocalizableField.PRODUCTS__SHORT_DESCRIPTION -> dbProduct.shortDescriptionLocalizableStringId
                LocalizableField.PRODUCT_COLLECTIONS__NAME,
                LocalizableField.PRODUCT_COLLECTIONS__DESCRIPTION,
                LocalizableField.PRODUCT_VARIATION_MAP_ENTRY_VALUES__VALUE,
                LocalizableField.PRODUCT_VARIATION_MAP_ENTRIES__NAME,
                LocalizableField.PRODUCT_INFORMATION__FIELD_CONTENT,
                LocalizableField.PRODUCT_CUSTOMIZATIONS__INSTRUCTIONS,
                LocalizableField.PRODUCT_CUSTOMIZATIONS__FIELD_NAME,
                LocalizableField.PRODUCT_CUSTOMIZATION_ALLOWED_VALUES__VALUE,
                LocalizableField.TAXONOMY_TYPES__NAME,
                LocalizableField.TAXONOMY_TYPES__GROUP_NAME,
                LocalizableField.TAXONOMY_TYPES__CLEAN_NAME,
                LocalizableField.TAXONOMY_ATTRIBUTES__NAME,
                LocalizableField.TAXONOMY_ATTRIBUTES__BRAND_TOOLTIP_MESSAGE,
                LocalizableField.TAXONOMY_ATTRIBUTE_VALUES__VALUE,
                LocalizableField.CATEGORY_TREE_NODES__DISPLAY_NAME,
                LocalizableField.CATEGORY_TREE_NODES__UNIQUE_DISPLAY_NAME,
                LocalizableField.PRODUCT_TAXONOMY_ATTRIBUTE_VALUES__STR_VALUE,
                LocalizableField.BRANDS__DESCRIPTION,
                -> error("Unsupported field $field")
            }!!

            LocalizableStringId(
                rootEntityId = productToken.id,
                field = field,
                stringId = stringId.value,
            )
        }
    }

    private fun runPendingTranslationJobs() {
        val currentState = jobPublisher.willRunJobs()
        jobPublisher.runJobs(true, listOf(TRANSLATIONS))
        jobPublisher.processJobs()
        jobPublisher.runJobs(currentState)
    }
}
