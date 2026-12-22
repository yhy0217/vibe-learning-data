package com.faire.product

import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductInformationEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductCustomization
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.createProductTranslation
import com.faire.catalogs.products.createProductVariationMap
import com.faire.catalogs.products.taxonomy.createProductInformation
import com.faire.catalogs.products.taxonomy.createProductTaxonomyAttributeValue
import com.faire.catalogs.products.updateProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.cache.WireResult
import com.faire.core.event.ServiceEventFixture
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.TranslationWriteResult
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getStyleName
import com.faire.core.protos.isSize
import com.faire.core.time.Clock
import com.faire.localization.BackendTranslationClientComponentTestModule
import com.faire.localization.DynamoLocalizable
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.product.BackendProductLocalizationSettings.ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Brand
import com.faire.proto.data.CreateTaxonomyAttributeValueRequest
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomizationTypeEnum
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.data.TaxonomyType
import com.faire.proto.data.UserRole
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.settings.TaxonomySetting.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_261117
import com.faire.settings.TaxonomySetting.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_261117
import com.faire.taxonomy.DbTaxonomyType
import com.faire.taxonomy.TaxonomyAttributeQueries
import com.faire.taxonomy.TaxonomyAttributeValueQueries
import com.faire.taxonomy.createTaxonomyAttribute
import com.faire.taxonomy.createTaxonomyAttributeValue
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.users.AdminUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import com.faire.core.localization.persistence.Translation as DynamoTranslation

private const val SOURCE_NAME = "Linen Throw Pillow"
private const val SOURCE_DESCRIPTION = "A stonewashed linen throw pillow with a hidden zip."
private const val SOURCE_SHORT_DESCRIPTION = "Stonewashed linen pillow"

private const val ENABLED_BUCKET = "enabled"

private const val SOURCE_INSTRUCTIONS = "Add your monogram"
private const val SOURCE_FIELD_CONTENT = "100% stonewashed linen"
private const val SOURCE_SECOND_INSTRUCTIONS = "Pick a thread colour"
private const val SOURCE_SECOND_FIELD_CONTENT = "Linen, cotton thread"
private const val SOURCE_ENTRY_NAME = "color"
private const val SOURCE_ENTRY_VALUE = "sage"
private const val SOURCE_SECOND_ENTRY_VALUE = "rust"
private const val SIZE_ENTRY_NAME = "size"
private const val SIZE_SMALL = "small"
private const val SIZE_LARGE = "large"

private const val HIBERNATE_NAME = "hibernate:name"
private const val HIBERNATE_DESCRIPTION = "hibernate:description"
private const val HIBERNATE_SHORT_DESCRIPTION = "hibernate:shortDescription"
private const val HIBERNATE_SIZE_LARGE = "hibernate:$SIZE_LARGE"

private const val SOURCE_TAXONOMY_NAME = "Throw Pillows"
private const val SOURCE_TAXONOMY_GROUP_NAME = "Home"
private const val SOURCE_TAXONOMY_CLEAN_NAME = "Pillows"
private const val SOURCE_ATTRIBUTE_NAME = "Material"
private const val SOURCE_ATTRIBUTE_VALUE = "Cotton"
private const val SOURCE_SECOND_ATTRIBUTE_VALUE = "Linen"
private const val HIBERNATE_TAXONOMY_NAME = "hibernate:taxonomyName"
private const val HIBERNATE_TAXONOMY_GROUP_NAME = "hibernate:taxonomyGroupName"
private const val HIBERNATE_TAXONOMY_CLEAN_NAME = "hibernate:taxonomyCleanName"

// From src/integrationTest/resources/backend_products_persistence_integration_test_strings.
private const val NOT_RETURNABLE_FOOD_MESSAGE = "Food items are not returnable"
private const val TARGET_CUSTOMER_ALL_MESSAGE = "All customers"

/**
 * Covers the wiring [DynamoLocalizableWireAdapter] needs to resolve monolith `Product`
 * translations for real: the extractor finding the string ids, the accessor reading them back out
 * of Dynamo, and the per-token gate routing between the raw and user-locale delegates.
 *
 * The `?:` ordering inside [DbBackendProduct.localize] and each child entity's own `localize` is
 * covered by `DbBackendProductLocalizeTest` against a stubbed `WireAdapter`, which can starve one
 * rung of the chain at a time. Tests land here when a real binding is what's under test, or when
 * the code reads product state directly — `localizeOptions` and `localizeAttributeValues` are
 * private and resolve their inputs off the entity, so a stubbed adapter cannot drive them.
 */
@TagProductArea(ProductArea.TRANSLATIONS)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule", BackendTranslationClientComponentTestModule::class)
internal class DbBackendProductDynamoLocalizationTest {
    // Seeding Dynamo translations is a *write*, and `FakeFaireDynamoDBClient` only throws on writes
    // to an unknown table -- reads return empty. This is the only test that seeds, so the in-memory
    // table is scoped here rather than installed for every backend test. Supplying override modules
    // customizes the builder, which rules out the shared-injector group.
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTestModule)
        .build()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory

    @Inject
    private lateinit var localizationDataWriter: LocalizationDataWriter

    @Inject
    private lateinit var extractor: LocalizableStringExtractor

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var dbTaxonomyTypeFactory: DbTaxonomyType.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    private lateinit var brand: Brand
    private lateinit var brandToken: Token<BRAND>

    @Before
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandToken = brand.token!!.toToken()
    }

    @Test
    fun `toWire resolves name description and shortDescription from dynamo when gate is enabled`() {
        val product = createLocalizableProduct()
        seedHibernateFrenchTranslations(product)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, true)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            seedDynamoFrenchTranslations(dbProduct)

            assertThat(settings.get(product.token, ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724))
                .describedAs("read gate")
                .isTrue()
            assertThat(localizationDataWriter.getTranslationMap(product.token.id, LocaleKey.FRENCH).values.map { it.text })
                .describedAs("seeded dynamo translations, read back")
                .containsExactlyInAnyOrder(
                    "dynamo:$SOURCE_NAME",
                    "dynamo:$SOURCE_DESCRIPTION",
                    "dynamo:$SOURCE_SHORT_DESCRIPTION",
                )

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbProduct)

            assertThat(wired.name).isEqualTo("dynamo:$SOURCE_NAME")
            assertThat(wired.description).isEqualTo("dynamo:$SOURCE_DESCRIPTION")
            assertThat(wired.shortDescription).isEqualTo("dynamo:$SOURCE_SHORT_DESCRIPTION")
        }
    }

    // The stubbed-adapter test pins the same ordering, but only a real accessor proves that a
    // Dynamo miss reads back as an empty translation map rather than throwing.
    @Test
    fun `toWire falls back to hibernate localized data when dynamo has no translation`() {
        val product = createLocalizableProduct()
        seedHibernateFrenchTranslations(product)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, true)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbProduct)

            assertThat(wired.name).isEqualTo(HIBERNATE_NAME)
            assertThat(wired.description).isEqualTo(HIBERNATE_DESCRIPTION)
            assertThat(wired.shortDescription).isEqualTo(HIBERNATE_SHORT_DESCRIPTION)
        }
    }

    @Test
    fun `toWire uses the hibernate path and ignores dynamo when gate is disabled`() {
        val product = createLocalizableProduct()
        seedHibernateFrenchTranslations(product)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, false)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            seedDynamoFrenchTranslations(dbProduct)

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbProduct)

            assertThat(wired.name).isEqualTo(HIBERNATE_NAME)
            assertThat(wired.description).isEqualTo(HIBERNATE_DESCRIPTION)
            assertThat(wired.shortDescription).isEqualTo(HIBERNATE_SHORT_DESCRIPTION)
        }
    }

    @Test
    fun `toWire list resolves opted-in and opted-out products correctly and preserves input order`() {
        val optedInProduct = createLocalizableProduct()
        val optedOutProduct = createLocalizableProduct()
        seedHibernateFrenchTranslations(optedInProduct)
        seedHibernateFrenchTranslations(optedOutProduct)

        // `override` selects a *named bucket*, so the configuration has to define one; with a
        // single-value write there is no `enabled` bucket and the override silently resolves back
        // to the default.
        settingsMutator.writeConfiguration(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724) {
            segments {
                testSegment {
                    name = ENABLED_BUCKET
                    directValue = true
                }
                default {
                    name = "disabled"
                    directValue = false
                }
            }
        }
        settingsMutator.override(
            optedInProduct.token,
            ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724,
            ENABLED_BUCKET,
        )

        transactor.callPrimary { session ->
            assertThat(settings.get(optedInProduct.token, ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724))
                .describedAs("read gate for the opted-in product")
                .isTrue()
            assertThat(settings.get(optedOutProduct.token, ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724))
                .describedAs("read gate for the opted-out product")
                .isFalse()

            val dbOptedIn = ProductQueries.findByToken(session, optedInProduct.token)
            val dbOptedOut = ProductQueries.findByToken(session, optedOutProduct.token)
            // Seed both so the opted-out product is proven to ignore Dynamo despite having translations.
            seedDynamoFrenchTranslations(dbOptedIn)
            seedDynamoFrenchTranslations(dbOptedOut)

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
                .toWire(listOf(dbOptedIn, dbOptedOut))

            assertThat(wired.map { it.token }).containsExactly(
                optedInProduct.token.id,
                optedOutProduct.token.id,
            )
            assertThat(wired[0].name).isEqualTo("dynamo:$SOURCE_NAME")
            assertThat(wired[0].description).isEqualTo("dynamo:$SOURCE_DESCRIPTION")
            assertThat(wired[0].shortDescription).isEqualTo("dynamo:$SOURCE_SHORT_DESCRIPTION")
            assertThat(wired[1].name).isEqualTo(HIBERNATE_NAME)
            assertThat(wired[1].description).isEqualTo(HIBERNATE_DESCRIPTION)
            assertThat(wired[1].shortDescription).isEqualTo(HIBERNATE_SHORT_DESCRIPTION)
        }
    }

    /**
     * Creates a monolith product carrying the three localizable string ids that
     * [LocalizableStringExtractor] needs to resolve Dynamo translations.
     */
    private fun createLocalizableProduct(
        taxonomyTypeToken: Token<TAXONOMY_TYPE>? = null,
    ): ProductEvent {
        val created = serviceEventFixture.createProduct(
            brandToken = brandToken,
            name = SOURCE_NAME,
            description = SOURCE_DESCRIPTION,
            shortDescription = SOURCE_SHORT_DESCRIPTION,
            taxonomyTypeToken = taxonomyTypeToken,
        )

        return serviceEventFixture.updateProduct(created.token) { event ->
            event.copy(
                nameLocalizableStringId = LocalizableStringIdentifier.generate(),
                descriptionLocalizableStringId = LocalizableStringIdentifier.generate(),
                extraDataForCatalogSync = event.extraDataForCatalogSync?.copy(
                    shortDescriptionLocalizableStringId = LocalizableStringIdentifier.generate(),
                ),
            )
        }
    }

    private fun seedHibernateFrenchTranslations(product: ProductEvent) {
        serviceEventFixture.createProductTranslation(
            productToken = product.token,
            brandToken = brandToken,
            localeKey = LocaleKey.FRENCH,
            nameTranslation = Translation(HIBERNATE_NAME, TRANSLATED),
            descriptionTranslation = Translation(HIBERNATE_DESCRIPTION, TRANSLATED),
            shortDescriptionTranslation = Translation(HIBERNATE_SHORT_DESCRIPTION, TRANSLATED),
        )
    }

    private fun seedDynamoFrenchTranslations(dbProduct: DbBackendProduct) {
        val stringIds = extractor.extract(dbProduct)

        // `createOrUpdateTranslation` maps every failure onto a return value, so an unasserted
        // seed would leave these tests silently falling back to Hibernate and still passing.
        assertThat(stringIds.keys.map { it.field })
            .containsExactlyInAnyOrder(
                LocalizableField.PRODUCTS__NAME,
                LocalizableField.PRODUCTS__DESCRIPTION,
                LocalizableField.PRODUCTS__SHORT_DESCRIPTION,
            )

        writeDynamoTranslations(stringIds)
    }

    private fun writeDynamoTranslations(
        stringIds: Map<LocalizableStringId, String>,
        locale: LocaleKey = LocaleKey.FRENCH,
    ) {
        val now = clock.currentInstant()
        for ((stringId, sourceText) in stringIds) {
            val result = localizationDataWriter.createOrUpdateTranslation(
                stringId = stringId,
                sourceText = sourceText,
                sourceLocale = LocaleKey.ENGLISH,
                translation = DynamoTranslation(
                    text = "dynamo:$sourceText",
                    source = TranslationSource.FAKE,
                    locale = locale,
                    state = TRANSLATED,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
            assertThat(result).isEqualTo(TranslationWriteResult.SUCCESS)
        }
    }

    /**
     * One fixture per child entity type, asserted together: each type needs its own
     * [LocalizableStringExtractor] mapping, and every child's translations resolve out of the
     * translation map keyed by the *product* root token rather than the child's own.
     */
    @Test
    fun `toWire resolves child entity translations from dynamo`() {
        val product = createLocalizableProduct()
        val customization = createLocalizableCustomization(product)
        createLocalizableProductInformation(product)
        createLocalizableVariationMap(product)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, true)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            val dbCustomization = dbProduct.getCustomizationsIncludingInactive()
                .single { it.token == customization.token }
            val dbEntry = dbProduct.variationMap.entries.single()
            seedDynamoTranslations(dbCustomization)
            seedDynamoTranslations(dbProduct.getProductInformation().single())
            seedDynamoTranslations(dbEntry)
            seedDynamoTranslations(dbEntry.valueEntries.single())

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbProduct)

            assertThat(wired.customizations.map { it.instructions })
                .containsExactly("dynamo:$SOURCE_INSTRUCTIONS")
            assertThat(wired.productInformation.map { it.fieldContent })
                .containsExactly("dynamo:$SOURCE_FIELD_CONTENT")
            val wiredEntry = wired.variationMap!!.entries.single()
            assertThat(wiredEntry.name).isEqualTo("dynamo:$SOURCE_ENTRY_NAME")
            assertThat(wiredEntry.entryValues.map { it.value_ })
                .containsExactly("dynamo:$SOURCE_ENTRY_VALUE")
            assertThat(wiredEntry.values).containsExactly("dynamo:$SOURCE_ENTRY_VALUE")
        }
    }

    @Test
    fun `toWire leaves child entities untranslated when the gate is disabled`() {
        val product = createLocalizableProduct()
        createLocalizableCustomization(product)
        createLocalizableProductInformation(product)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, false)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            seedDynamoTranslations(dbProduct.getCustomizationsIncludingInactive().single())
            seedDynamoTranslations(dbProduct.getProductInformation().single())

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbProduct)

            assertThat(wired.customizations.map { it.instructions }).containsExactly(SOURCE_INSTRUCTIONS)
            assertThat(wired.productInformation.map { it.fieldContent }).containsExactly(SOURCE_FIELD_CONTENT)
        }
    }

    /**
     * A cached raw proto can list child entities in a different order from the entity it is later
     * localized against, e.g. a proto wired inside a write transaction and an entity freshly loaded
     * on read. Reversing every child list in the raw proto guarantees that mismatch against the
     * entity it was wired from, so each child has to resolve its own translation by identity.
     */
    @Test
    fun `localize resolves child entities by identity rather than position`() {
        val product = createLocalizableProduct()
        createLocalizableCustomization(product)
        createLocalizableCustomization(product, instructions = SOURCE_SECOND_INSTRUCTIONS)
        createLocalizableProductInformation(product)
        createLocalizableProductInformation(
            product = product,
            fieldName = ProductInformation.FieldName.FOOD_AND_BEVERAGE_INGREDIENTS,
            fieldContent = SOURCE_SECOND_FIELD_CONTENT,
        )
        createTaxonomyAttributeValues(product)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, true)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            dbProduct.getCustomizationsIncludingInactive().forEach { seedDynamoTranslations(it) }
            dbProduct.getProductInformation().forEach { seedDynamoTranslations(it) }

            val wireResult = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
                .toWireResult(dbProduct) as WireResult.DynamoLocalized
            val expected = wireResult.message
            val adapter = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
            val localizedFromReversed = adapter.checkStatus {
                dbProduct.localize(wireResult.nonLocalized.withReversedChildren(), adapter)
            }

            assertThat(expected.customizations.map { it.instructions })
                .containsExactlyInAnyOrder("dynamo:$SOURCE_INSTRUCTIONS", "dynamo:$SOURCE_SECOND_INSTRUCTIONS")
            assertThat(expected.productInformation.map { it.fieldContent })
                .containsExactlyInAnyOrder("dynamo:$SOURCE_FIELD_CONTENT", "dynamo:$SOURCE_SECOND_FIELD_CONTENT")
            assertThat(expected.attributeValues.flatMap { group -> group.values.map { it.value_ ?: it.intValue } })
                .containsExactlyInAnyOrder("fr:Cotton", "fr:Linen", 7L)

            assertThat(localizedFromReversed.customizations)
                .containsExactlyInAnyOrderElementsOf(expected.customizations)
            assertThat(localizedFromReversed.productInformation)
                .containsExactlyInAnyOrderElementsOf(expected.productInformation)
            assertThat(localizedFromReversed.attributeValues.associate { it.attribute!!.token to it.values.toSet() })
                .isEqualTo(expected.attributeValues.associate { it.attribute!!.token to it.values.toSet() })
        }
    }

    @Test
    fun `localize resolves options by token rather than position`() {
        val product = createProductWithStyleAndSizeOptions()
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, true)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            seedDynamoVariationMapTranslations(dbProduct)

            val adapter = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
            val wireResult = adapter.toWireResult(dbProduct) as WireResult.DynamoLocalized
            val expected = wireResult.message
            val localizedFromReversed = dbProduct.localize(wireResult.nonLocalized.withReversedChildren(), adapter)

            assertThat(expected.options).hasSize(3)
            assertThat(localizedFromReversed.options).containsExactlyInAnyOrderElementsOf(expected.options)
        }
    }

    /**
     * `displayName` is the only wired field that is *derived* rather than translated: it is rebuilt
     * by rejoining the localized variation values, so a miss corrupts the whole option label rather
     * than leaving one string in English.
     */
    @Test
    fun `toWire rejoins option displayName from the localized variation values`() {
        val product = createLocalizableProduct()
        createLocalizableVariationMap(product)
        createOptionWithVariation(product)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, true)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            val dbEntry = dbProduct.variationMap.entries.single()
            seedDynamoTranslations(dbEntry)
            seedDynamoTranslations(dbEntry.valueEntries.single())

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbProduct)

            val wiredOption = wired.options.single()
            assertThat(wiredOption.variations.map { it.name })
                .containsExactly("dynamo:$SOURCE_ENTRY_NAME")
            assertThat(wiredOption.variations.map { it.value_ })
                .containsExactly("dynamo:$SOURCE_ENTRY_VALUE")
            assertThat(wiredOption.displayName).isEqualTo("dynamo:$SOURCE_ENTRY_VALUE")
        }
    }

    @Test
    fun `toWire re-derives styleGroups from the localized option variations`() {
        val product = createProductWithStyleAndSizeOptions()
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, true)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            seedDynamoVariationMapTranslations(dbProduct)

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbProduct)

            assertThat(wired.styleGroups.keys)
                .containsExactlyInAnyOrder("dynamo:$SOURCE_ENTRY_VALUE", "dynamo:$SOURCE_SECOND_ENTRY_VALUE")
            val optionsByToken = wired.options.associateBy { it.token!! }
            for ((styleName, styleGroup) in wired.styleGroups) {
                val styleOptions = styleGroup.optionTokens.map { optionsByToken.getValue(it) }
                assertThat(styleOptions.map { it.getStyleName() }).containsOnly(styleName)
                assertThat(styleGroup.styleVariations)
                    .containsExactlyElementsOf(styleOptions.first().variations.filter { !it.isSize() })
            }
            val sageGroup = wired.styleGroups.getValue("dynamo:$SOURCE_ENTRY_VALUE")
            val sageSizes = sageGroup.optionTokens
                .map { optionsByToken.getValue(it).variations.single { variation -> variation.isSize() }.value_ }
            assertThat(sageSizes).containsExactly("dynamo:$SIZE_SMALL", "dynamo:$SIZE_LARGE")
            assertThat(wired.styleGroups.getValue("dynamo:$SOURCE_SECOND_ENTRY_VALUE").optionTokens).hasSize(1)
        }
    }

    @Test
    fun `toWire derives a style group's selling method from the localized sibling options`() {
        val product = createProductWithStyleAndSizeOptions(sageLargeSoldInPrePacks = true)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, true)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            seedDynamoVariationMapTranslations(dbProduct)

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbProduct)

            assertThat(wired.styleGroups.getValue("dynamo:$SOURCE_ENTRY_VALUE").sellingMethod)
                .isEqualTo(Product.SellingMethod.PREPACK)
            assertThat(wired.styleGroups.getValue("dynamo:$SOURCE_SECOND_ENTRY_VALUE").sellingMethod)
                .isEqualTo(Product.SellingMethod.CASE)
        }
    }

    @Test
    fun `toWire keeps the brand's size order when a size value has a hibernate translation`() {
        val product = createProductWithStyleAndSizeOptions()
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, false)
        transactor.callPrimary { session ->
            val largeValue = ProductQueries.findByToken(session, product.token).variationMap.entries
                .single { it.type == ProductVariationType.SIZE }
                .valueEntries
                .single { it.value == SIZE_LARGE }
            DbBackendProductVariationMapEntryValue.DbLocalizedData.create(
                session = session,
                mapEntryValue = largeValue,
                localeKey = LocaleKey.SPANISH,
                valueTranslation = Translation(HIBERNATE_SIZE_LARGE, TRANSLATED),
            )
        }

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.SPANISH).toWire(dbProduct)

            val optionsByToken = wired.options.associateBy { it.token!! }
            val sageSizes = wired.styleGroups.getValue(SOURCE_ENTRY_VALUE).optionTokens
                .map { optionsByToken.getValue(it).variations.single { variation -> variation.isSize() }.value_ }
            assertThat(sageSizes).containsExactly(SIZE_SMALL, HIBERNATE_SIZE_LARGE)
        }
    }

    /**
     * The standalone product-option wire cache root reaches Dynamo through
     * [DbBackendProductOption.localize] rather than through the product. Translations are stored
     * and gated against the aggregate root, so the option reports the *product* token from
     * [DynamoLocalizable.rootEntityToken] — that token is both the Dynamo partition key the
     * translations are written under and the key the per-token feature gate resolves against.
     */
    @Test
    fun `toWire localizes a standalone product option from dynamo`() {
        val product = createLocalizableProduct()
        createLocalizableVariationMap(product)
        val option = createOptionWithVariation(product)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, true)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            val dbEntry = dbProduct.variationMap.entries.single()
            seedDynamoTranslations(dbEntry)
            seedDynamoTranslations(dbEntry.valueEntries.single())
            val dbOption = ProductOptionQueries.findByToken(session, option.token)

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbOption)

            assertThat(wired.variations.map { it.name }).containsExactly("dynamo:$SOURCE_ENTRY_NAME")
            assertThat(wired.variations.map { it.value_ }).containsExactly("dynamo:$SOURCE_ENTRY_VALUE")
            assertThat(wired.displayName).isEqualTo("dynamo:$SOURCE_ENTRY_VALUE")
        }
    }

    @Test
    fun `toWire leaves a standalone product option untranslated when the gate is disabled`() {
        val product = createLocalizableProduct()
        createLocalizableVariationMap(product)
        val option = createOptionWithVariation(product)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, false)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            val dbEntry = dbProduct.variationMap.entries.single()
            seedDynamoTranslations(dbEntry)
            seedDynamoTranslations(dbEntry.valueEntries.single())
            val dbOption = ProductOptionQueries.findByToken(session, option.token)

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbOption)

            assertThat(wired.variations.map { it.name }).containsExactly(SOURCE_ENTRY_NAME)
            assertThat(wired.variations.map { it.value_ }).containsExactly(SOURCE_ENTRY_VALUE)
            assertThat(wired.displayName).isEqualTo(SOURCE_ENTRY_VALUE)
        }
    }

    @Test
    fun `toWire reads the nested taxonomy type from dynamo when both toggles are on`() {
        val dbTaxonomyType = createTaxonomyTypeWithFrenchHibernateText()
        val product = createLocalizableProduct(taxonomyTypeToken = dbTaxonomyType.token)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, true)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_261117, true)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            seedDynamoFrenchTranslations(dbProduct)
            seedDynamoTranslations(dbTaxonomyType)

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbProduct)

            assertThat(wired.taxonomyType?.name).isEqualTo("dynamo:$SOURCE_TAXONOMY_NAME")
            assertThat(wired.taxonomyType?.groupName).isEqualTo("dynamo:$SOURCE_TAXONOMY_GROUP_NAME")
            assertThat(wired.taxonomyType?.cleanName).isEqualTo("dynamo:$SOURCE_TAXONOMY_CLEAN_NAME")
            assertThat(wired.name).isEqualTo("dynamo:$SOURCE_NAME")
        }
    }

    @Test
    fun `toWire re-reads the nested taxonomy type from hibernate when the taxonomy toggle is off`() {
        val dbTaxonomyType = createTaxonomyTypeWithFrenchHibernateText()
        val product = createLocalizableProduct(taxonomyTypeToken = dbTaxonomyType.token)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, true)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_261117, false)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            seedDynamoFrenchTranslations(dbProduct)
            seedDynamoTranslations(dbTaxonomyType)

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbProduct)

            assertThat(wired.taxonomyType?.name).isEqualTo(HIBERNATE_TAXONOMY_NAME)
            assertThat(wired.taxonomyType?.groupName).isEqualTo(HIBERNATE_TAXONOMY_GROUP_NAME)
            assertThat(wired.taxonomyType?.cleanName)
                .describedAs("cleanName resolves from cleanNameTranslation, not nameTranslation")
                .isEqualTo(HIBERNATE_TAXONOMY_CLEAN_NAME)
            assertThat(wired.name)
                .describedAs("product's own fields still resolve from dynamo")
                .isEqualTo("dynamo:$SOURCE_NAME")
        }
    }

    @Test
    fun `toWire uses the nested taxonomy type columns for english`() {
        val dbTaxonomyType = createTaxonomyTypeWithFrenchHibernateText()
        val product = createLocalizableProduct(taxonomyTypeToken = dbTaxonomyType.token)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, true)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_261117, true)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            seedDynamoTranslations(dbTaxonomyType)
            seedDynamoTranslations(dbTaxonomyType, LocaleKey.ENGLISH)

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.ENGLISH).toWire(dbProduct)

            assertThat(wired.taxonomyType?.name).isEqualTo(SOURCE_TAXONOMY_NAME)
            assertThat(wired.taxonomyType?.groupName).isEqualTo(SOURCE_TAXONOMY_GROUP_NAME)
            assertThat(wired.taxonomyType?.cleanName).isEqualTo(SOURCE_TAXONOMY_CLEAN_NAME)
        }
    }

    @Test
    fun `toWire reads nested taxonomy attribute names and values from dynamo when both toggles are on`() {
        val product = createLocalizableProduct()
        val attribute = createMaterialAttributeWithFrenchHibernateText(product)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, true)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_261117, true)
        seedDynamoAttributeTranslations(attribute)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbProduct)

            val group = wired.attributeValues.single()
            assertThat(group.attribute?.name).isEqualTo("dynamo:$SOURCE_ATTRIBUTE_NAME")
            assertThat(group.values.map { it.value_ })
                .containsExactlyInAnyOrder("dynamo:$SOURCE_ATTRIBUTE_VALUE", "dynamo:$SOURCE_SECOND_ATTRIBUTE_VALUE")
        }
    }

    @Test
    fun `toWire re-reads nested taxonomy attribute names and values from hibernate when the attribute toggle is off`() {
        val product = createLocalizableProduct()
        val attribute = createMaterialAttributeWithFrenchHibernateText(product)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, true)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_261117, false)
        seedDynamoAttributeTranslations(attribute)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbProduct)

            val group = wired.attributeValues.single()
            assertThat(group.attribute?.name).isEqualTo("fr:$SOURCE_ATTRIBUTE_NAME")
            assertThat(group.values.map { it.value_ })
                .containsExactlyInAnyOrder("fr:$SOURCE_ATTRIBUTE_VALUE", "fr:$SOURCE_SECOND_ATTRIBUTE_VALUE")
        }
    }

    @Test
    fun `toWire uses the nested taxonomy attribute columns for english`() {
        val product = createLocalizableProduct()
        val attribute = createMaterialAttributeWithFrenchHibernateText(product)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, true)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_261117, true)
        seedDynamoAttributeTranslations(attribute)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.ENGLISH).toWire(dbProduct)

            val group = wired.attributeValues.single()
            assertThat(group.attribute?.name).isEqualTo(SOURCE_ATTRIBUTE_NAME)
            assertThat(group.values.map { it.value_ })
                .containsExactlyInAnyOrder(SOURCE_ATTRIBUTE_VALUE, SOURCE_SECOND_ATTRIBUTE_VALUE)
        }
    }

    private fun createMaterialAttributeWithFrenchHibernateText(product: ProductEvent): MaterialAttribute {
        val adminUser = adminUserTesterFactory.create(additionalRoles = listOf(UserRole.TAXONOMY_EDITOR))
        val attributeToken = adminUser.createTaxonomyAttribute(
            name = SOURCE_ATTRIBUTE_NAME,
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        ).attribute!!.token!!.toToken<TAXONOMY_ATTRIBUTE>()
        transactor.callPrimary { session ->
            TaxonomyAttributeQueries.findByToken(session, attributeToken)
                .setName(session, "fr:$SOURCE_ATTRIBUTE_NAME", LocaleKey.FRENCH)
        }
        val valueTokens = listOf(SOURCE_ATTRIBUTE_VALUE, SOURCE_SECOND_ATTRIBUTE_VALUE).map { value ->
            val valueToken = adminUser.createTaxonomyAttributeValue(
                request = CreateTaxonomyAttributeValueRequest(
                    value_ = TaxonomyAttributeValue(taxonomyAttributeToken = attributeToken.id, value_ = value),
                ),
            ).value_!!.token!!.toToken<TAXONOMY_ATTRIBUTE_VALUE>()
            transactor.callPrimary { session ->
                TaxonomyAttributeValueQueries.findByToken(session, valueToken)
                    .setValue(session, "fr:$value", LocaleKey.FRENCH)
            }
            serviceEventFixture.createProductTaxonomyAttributeValue(
                productToken = product.token,
                brandToken = brandToken,
                taxonomyAttributeToken = attributeToken,
                taxonomyAttributeValueToken = valueToken,
            )
            valueToken
        }
        return MaterialAttribute(attributeToken = attributeToken, valueTokens = valueTokens)
    }

    private fun seedDynamoAttributeTranslations(attribute: MaterialAttribute) {
        transactor.callPrimary { session ->
            seedDynamoTranslations(TaxonomyAttributeQueries.findByToken(session, attribute.attributeToken))
            for (valueToken in attribute.valueTokens) {
                seedDynamoTranslations(TaxonomyAttributeValueQueries.findByToken(session, valueToken))
            }
        }
    }

    private data class MaterialAttribute(
        val attributeToken: Token<TAXONOMY_ATTRIBUTE>,
        val valueTokens: List<Token<TAXONOMY_ATTRIBUTE_VALUE>>,
    )

    private fun createTaxonomyTypeWithFrenchHibernateText(): DbTaxonomyType {
        return transactor.callPrimary { session ->
            val dbTaxonomyType = dbTaxonomyTypeFactory.create(
                session = session,
                name = SOURCE_TAXONOMY_NAME,
                groupName = SOURCE_TAXONOMY_GROUP_NAME,
                cleanName = SOURCE_TAXONOMY_CLEAN_NAME,
                targetCustomer = TaxonomyType.TargetCustomer.ALL_CUSTOMERS,
            )
            dbTaxonomyType.setName(session, HIBERNATE_TAXONOMY_NAME, LocaleKey.FRENCH)
            dbTaxonomyType.setGroupName(session, HIBERNATE_TAXONOMY_GROUP_NAME, LocaleKey.FRENCH)
            dbTaxonomyType.setCleanName(session, HIBERNATE_TAXONOMY_CLEAN_NAME, LocaleKey.FRENCH)
            session.update(dbTaxonomyType)
            dbTaxonomyType
        }
    }

    /**
     * Translator-built fields are baked by `toWireImpl`, which for an opted-in product runs against
     * the raw adapter's no-op translator and yields resource keys; `localize` re-derives them
     * against the user's locale. Asserted in English because [FakeExplicitLocaleStringTranslator]
     * only translates English-family locales, so a non-English assertion cannot tell a real
     * translation from the key.
     */
    @Test
    fun `toWire re-derives the non-returnable reason message for opted-in products`() {
        val product = createLocalizableProduct()
        serviceEventFixture.updateProduct(product.token) { event ->
            event.copy(nonReturnableReason = Product.NonReturnableReason.FOOD)
        }
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, true)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.ENGLISH).toWire(dbProduct)

            assertThat(wired.nonReturnableReasonData?.defaultMessage)
                .describedAs("the raw pass's no-op translator must not reach the wired proto")
                .isEqualTo(NOT_RETURNABLE_FOOD_MESSAGE)
        }
    }

    /**
     * `targetCustomerDisplayName` is the taxonomy type's own translator-built field, re-derived by
     * the nested type's own `localize` for the same reason.
     */
    @Test
    fun `toWire re-derives the taxonomy target customer display name for opted-in products`() {
        val taxonomyTypeToken = transactor.callPrimary { session ->
            dbTaxonomyTypeFactory.create(
                session = session,
                name = SOURCE_TAXONOMY_NAME,
                groupName = SOURCE_TAXONOMY_GROUP_NAME,
                cleanName = SOURCE_TAXONOMY_NAME,
                targetCustomer = TaxonomyType.TargetCustomer.ALL_CUSTOMERS,
            ).token
        }
        val product = createLocalizableProduct(taxonomyTypeToken = taxonomyTypeToken)
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_FOR_BACKEND_PRODUCTS_260724, true)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.ENGLISH).toWire(dbProduct)

            assertThat(wired.taxonomyType?.targetCustomerDisplayName)
                .describedAs("the raw pass's no-op translator must not reach the wired proto")
                .isEqualTo(TARGET_CUSTOMER_ALL_MESSAGE)
        }
    }

    private fun createProductWithStyleAndSizeOptions(sageLargeSoldInPrePacks: Boolean = false): ProductEvent {
        val product = createLocalizableProduct()
        createStyleAndSizeVariationMap(product)
        val now = clock.currentDateTime()
        createOptionWithVariation(product, SOURCE_ENTRY_VALUE, SIZE_SMALL, createdAt = now.minusMinutes(2))
        createOptionWithVariation(
            product = product,
            colorValue = SOURCE_ENTRY_VALUE,
            sizeValue = SIZE_LARGE,
            createdAt = now.minusMinutes(1),
            soldInPrePacks = sageLargeSoldInPrePacks,
        )
        createOptionWithVariation(product, SOURCE_SECOND_ENTRY_VALUE, SIZE_SMALL, createdAt = now)
        return product
    }

    private fun createOptionWithVariation(
        product: ProductEvent,
        colorValue: String = SOURCE_ENTRY_VALUE,
        sizeValue: String? = null,
        createdAt: DateTime = clock.currentDateTime(),
        soldInPrePacks: Boolean = false,
    ): ProductOptionEvent {
        return serviceEventFixture.createProductOption(
            productToken = product.token,
            brandToken = brandToken,
            createdAt = createdAt,
            soldInPrePacks = soldInPrePacks,
            productVariations = listOfNotNull(
                ProductOptionEvent.ProductVariation(name = SOURCE_ENTRY_NAME, value = colorValue),
                sizeValue?.let { ProductOptionEvent.ProductVariation(name = SIZE_ENTRY_NAME, value = it) },
            ),
        )
    }

    private fun createLocalizableCustomization(
        product: ProductEvent,
        instructions: String = SOURCE_INSTRUCTIONS,
    ): ProductCustomizationEvent {
        return serviceEventFixture.createProductCustomization(
            productToken = product.token,
            brandToken = brandToken,
            type = ProductCustomizationTypeEnum.CustomizationType.TEXT,
            required = false,
            minOrderQuantity = InventoryQuantity.Quantity.Zero,
            instructions = instructions,
            instructionsLocalizableStringId = LocalizableStringIdentifier.generate(),
            retailerInputMaxChars = 255,
            active = true,
            localizedData = listOf(),
            additionalChargeAmount = listOf(),
        )
    }

    private fun createLocalizableProductInformation(
        product: ProductEvent,
        fieldName: ProductInformation.FieldName = ProductInformation.FieldName.APPAREL_FABRIC_CONTENT,
        fieldContent: String = SOURCE_FIELD_CONTENT,
    ): ProductInformationEvent {
        return serviceEventFixture.createProductInformation(
            productToken = product.token,
            brandToken = brandToken,
            fieldName = fieldName,
            fieldContent = fieldContent,
            fieldContentLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
    }

    private fun createTaxonomyAttributeValues(product: ProductEvent) {
        val adminUser = adminUserTesterFactory.create(additionalRoles = listOf(UserRole.TAXONOMY_EDITOR))
        val materialToken = adminUser.createTaxonomyAttribute(
            name = "Material",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        ).attribute!!.token!!.toToken<TAXONOMY_ATTRIBUTE>()
        for (value in listOf("Cotton", "Linen")) {
            val valueToken = adminUser.createTaxonomyAttributeValue(
                request = CreateTaxonomyAttributeValueRequest(
                    value_ = TaxonomyAttributeValue(taxonomyAttributeToken = materialToken.id, value_ = value),
                ),
            ).value_!!.token!!.toToken<TAXONOMY_ATTRIBUTE_VALUE>()
            transactor.callPrimary { session ->
                TaxonomyAttributeValueQueries.findByToken(session, valueToken)
                    .setValue(session, "fr:$value", LocaleKey.FRENCH)
            }
            serviceEventFixture.createProductTaxonomyAttributeValue(
                productToken = product.token,
                brandToken = brandToken,
                taxonomyAttributeToken = materialToken,
                taxonomyAttributeValueToken = valueToken,
            )
        }
        val lengthToken = adminUser.createTaxonomyAttribute(
            name = "Length",
            type = TaxonomyAttributeType.INTEGER,
            valueLowerLimit = 0L,
            valueUpperLimit = 500L,
        ).attribute!!.token!!.toToken<TAXONOMY_ATTRIBUTE>()
        serviceEventFixture.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brandToken,
            taxonomyAttributeToken = lengthToken,
            taxonomyAttributeValueToken = null,
            intValue = 7L,
        )
    }

    private fun createLocalizableVariationMap(product: ProductEvent): ProductVariationMapEvent {
        return serviceEventFixture.createProductVariationMap(
            productToken = product.token,
            brandToken = brandToken,
            localizableVariationMapEntry(SOURCE_ENTRY_NAME, ProductVariationType.COLOR, SOURCE_ENTRY_VALUE),
        )
    }

    private fun createStyleAndSizeVariationMap(product: ProductEvent): ProductVariationMapEvent {
        return serviceEventFixture.createProductVariationMap(
            productToken = product.token,
            brandToken = brandToken,
            localizableVariationMapEntry(
                SOURCE_ENTRY_NAME,
                ProductVariationType.COLOR,
                SOURCE_ENTRY_VALUE,
                SOURCE_SECOND_ENTRY_VALUE,
            ),
            localizableVariationMapEntry(SIZE_ENTRY_NAME, ProductVariationType.SIZE, SIZE_SMALL, SIZE_LARGE),
        )
    }

    private fun localizableVariationMapEntry(
        name: String,
        type: ProductVariationType,
        vararg values: String,
    ): ProductVariationMapEvent.Entry {
        return ProductVariationMapEvent.Entry(
            name = name,
            type = type,
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
            values = values.mapIndexed { index, value ->
                ProductVariationMapEvent.Value(
                    value = value,
                    orderIndex = index,
                    images = listOf(),
                    valueLocalizableStringId = LocalizableStringIdentifier.generate(),
                )
            },
        )
    }

    /**
     * Seeds a French Dynamo translation for every localizable field the extractor finds on
     * [entity], asserting the write so an unseeded field cannot leave a test silently passing on
     * the Hibernate fallback.
     */
    private fun seedDynamoTranslations(entity: DynamoLocalizable, locale: LocaleKey = LocaleKey.FRENCH) {
        val stringIds = extractor.extract(entity)
        assertThat(stringIds).describedAs("extracted string ids for ${entity::class.simpleName}").isNotEmpty()
        writeDynamoTranslations(stringIds, locale)
    }

    private fun seedDynamoVariationMapTranslations(dbProduct: DbBackendProduct) {
        for (entry in dbProduct.variationMap.entries) {
            seedDynamoTranslations(entry)
            entry.valueEntries.forEach { seedDynamoTranslations(it) }
        }
    }
}

private fun Product.withReversedChildren(): Product {
    return copy(
        customizations = customizations.reversed(),
        productInformation = productInformation.reversed(),
        attributeValues = attributeValues.reversed().map { group -> group.copy(values = group.values.reversed()) },
        options = options.reversed(),
    )
}
