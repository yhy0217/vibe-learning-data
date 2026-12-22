package com.faire.catalogs.persistence

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.entities.DbCatalogProductInformation
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.TaxonomyAttributeQueries
import com.faire.catalogs.persistence.queries.TaxonomyAttributeValueQueries
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyType
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireResult
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.LocalizationKeyIndexBuilder
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.localization.DynamoLocalizable
import com.faire.localization.DynamoLocalizationIndexStores
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.LocalizationKey
import com.faire.localization.LocalizationKeyIndex
import com.faire.localization.LocalizationKeyIndexEntries
import com.faire.localization.LocalizationKeyIndexStore
import com.faire.localization.Translation.State
import com.faire.localization.TranslationSource
import com.faire.persistence.ForAllSql
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.queryinterceptor.QueryInterceptor
import com.faire.persistence.queryinterceptor.QueryInterceptor.BeforeQueryRunParam
import com.faire.product.ProductBuilder
import com.faire.product.ProductLocalizationKeyIndex
import com.faire.products.taxonomy.createTaxonomyAttribute
import com.faire.products.taxonomy.createTaxonomyAttributeValue
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.proto.data.Product
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.TaxonomyAttributeValueEvent
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

private const val CARE_INSTRUCTIONS = "Hand wash"
private const val EDITED_CARE_INSTRUCTIONS = "Dry clean only"
private const val THREAD_COUNT = 300L

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class DbCatalogProductLocalizationKeyIndexTest {

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestCatalogsAppModule)
            bindSet<QueryInterceptor>(ForAllSql::class.java) {
                toInstance(indexedTableQueryRecorder)
            }
        }
    }

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory

    @Inject
    private lateinit var localizationDataWriter: LocalizationDataWriter

    @Inject
    private lateinit var extractor: LocalizableStringExtractor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productTaxonomyAttributeValueFactory: DbCatalogProductTaxonomyAttributeValue.Factory

    @Inject
    private lateinit var productCustomizationFactory: DbCatalogProductCustomization.Factory

    @Inject
    private lateinit var productInformationFactory: DbCatalogProductInformation.Factory

    @Inject
    @DynamoLocalizationIndexStores
    private lateinit var indexStores: Map<TokenType, @JvmSuppressWildcards LocalizationKeyIndexStore<*>>

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `index records the string ids of the product and its localizable children by key`() {
        val productToken = createProduct()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val index = buildIndex(dbProduct)

            assertThat(index.resolve(ProductLocalizationKeyIndex.name))
                .isEqualTo(dbProduct.nameLocalizableStringId.uuid())
            assertThat(index.resolve(ProductLocalizationKeyIndex.description))
                .isEqualTo(dbProduct.descriptionLocalizableStringId.uuid())

            val dbEntries = dbProduct.variationMap.entries
            assertThat(dbEntries).isNotEmpty()
            for (dbEntry in dbEntries) {
                val entryName = dbEntry.name.normalizedName
                assertThat(index.resolve(ProductLocalizationKeyIndex.entryName(entryName)))
                    .isEqualTo(dbEntry.nameLocalizableStringId.uuid())
                for (dbValue in dbEntry.valueEntries) {
                    assertThat(
                        index.resolve(
                            ProductLocalizationKeyIndex.entryValue(entryName = entryName, value = dbValue.value),
                        ),
                    )
                        .isEqualTo(dbValue.valueLocalizableStringId.uuid())
                }
            }

            val dbCustomization = dbProduct.getCustomizationsIncludingInactive().single()
            assertThat(index.resolve(ProductLocalizationKeyIndex.customizationInstructions(dbCustomization.token.id)))
                .isEqualTo(dbCustomization.instructionsLocalizableStringId.uuid())
            assertThat(index.resolve(ProductLocalizationKeyIndex.customizationFieldName(dbCustomization.token.id)))
                .isEqualTo(dbCustomization.fieldNameLocalizableStringId.uuid())
            assertThat(dbCustomization.allowedValues).hasSize(2)
            for (dbAllowedValue in dbCustomization.allowedValues) {
                assertThat(index.resolve(ProductLocalizationKeyIndex.allowedValue(dbAllowedValue.token.id)))
                    .isEqualTo(dbAllowedValue.valueLocalizableStringId.uuid())
            }

            val dbInformation = dbProduct.getProductInformation().single()
            assertThat(index.resolve(ProductLocalizationKeyIndex.informationContent(dbInformation.fieldName.name)))
                .isEqualTo(dbInformation.fieldContentLocalizableStringId.uuid())

            val dbAttributeValues = dbProduct.getTaxonomyAttributeValues(includeDeleted = false)
            assertThat(dbAttributeValues.mapNotNull { it.taxonomyAttributeValueToken }).hasSize(1)
            assertThat(dbAttributeValues.mapNotNull { it.strValue }).containsExactly(CARE_INSTRUCTIONS)
            assertThat(dbAttributeValues.mapNotNull { it.intValue }).containsExactly(THREAD_COUNT)
            for (dbAttributeValue in dbAttributeValues) {
                assertThat(index.resolve(dbAttributeValue.strValueKey()))
                    .isEqualTo(dbAttributeValue.strValueLocalizableStringId.uuid())
            }
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `index records taxonomy string ids under their own roots for the type and brand-tagged values only`() {
        val type = serviceEventFixture.createTaxonomyType(
            name = "Linen shirts",
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
            groupNameLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
        val brandTaggedValue = createConstrainedTaxonomyAttributeValue(attributeName = "Fabric", value = "Linen")
        val gptTaggedValue = createConstrainedTaxonomyAttributeValue(attributeName = "Season", value = "Summer")
        val productToken = productBuilderProvider.get().build(brand).token!!.toToken<PRODUCT>()
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            dbProduct.setTaxonomyType(session, TaxonomyTypeQueries.getTypeByTokenOrNull(session, type.token))
            for ((value, source) in listOf(
                brandTaggedValue to ProductAttributeValueSource.BRAND_TAG,
                gptTaggedValue to ProductAttributeValueSource.GPT_TAG,
            )) {
                productTaxonomyAttributeValueFactory.createConstrainedProductTaxonomyAttributeValue(
                    session = session,
                    dbTaxonomyAttributeValue = TaxonomyAttributeValueQueries.findByToken(session, value.token),
                    dbProduct = dbProduct,
                    source = source,
                )
            }
        }

        transactor.callPrimary { session ->
            val index = buildIndex(ProductQueries.findByToken(session, productToken))
            val brandTaggedAttribute = TaxonomyAttributeQueries.findByToken(
                session,
                brandTaggedValue.taxonomyAttributeToken,
            )

            assertThat(
                index.entries.stringId(
                    rootEntityId = type.token.id,
                    key = LocalizationKey(LocalizableField.TAXONOMY_TYPES__NAME, type.token.id),
                ),
            ).isEqualTo(
                LocalizableStringId(
                    rootEntityId = type.token.id,
                    field = LocalizableField.TAXONOMY_TYPES__NAME,
                    stringId = type.nameLocalizableStringId!!.value,
                ),
            )
            assertThat(index.resolve(LocalizationKey(LocalizableField.TAXONOMY_TYPES__GROUP_NAME, type.token.id)))
                .isEqualTo(type.groupNameLocalizableStringId.uuid())
            assertThat(index.resolve(attributeNameKey(brandTaggedAttribute.token)))
                .isEqualTo(brandTaggedAttribute.nameLocalizableStringId.uuid())
            assertThat(index.resolve(attributeValueKey(brandTaggedValue.token)))
                .isEqualTo(brandTaggedValue.valueLocalizableStringId.uuid())
            assertThat(index.resolve(attributeNameKey(gptTaggedValue.taxonomyAttributeToken))).isNull()
            assertThat(index.resolve(attributeValueKey(gptTaggedValue.token))).isNull()
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `index of a product without a taxonomy type records no type`() {
        val productToken = createProduct(withTaxonomyAttributeValues = false)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            dbProduct.setTaxonomyType(session, dbTaxonomyType = null)

            assertThat(buildIndex(dbProduct).entries.stringIds?.keys).doesNotContain(
                LocalizableField.TAXONOMY_TYPES__NAME.name,
                LocalizableField.TAXONOMY_TYPES__GROUP_NAME.name,
            )
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `option variations resolve to the string ids of the entry and value they join`() {
        val productToken = createProduct()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val index = buildIndex(dbProduct)
            val rawOptionsByToken = rawProduct(dbProduct).options.associateBy { it.token!! }

            for (dbOption in dbProduct.getNonDeletedOptions()) {
                val rawVariationsByName = rawOptionsByToken.getValue(dbOption.token.id)
                    .variations
                    .associateBy { it.name }
                for (dbVariation in dbOption.getOrderedVariations()) {
                    val rawVariation = rawVariationsByName.getValue(dbVariation.name)
                    val entryName = rawVariation.name!!
                    assertThat(index.resolve(ProductLocalizationKeyIndex.entryName(entryName)))
                        .isEqualTo(dbVariation.nameLocalizableStringId.uuid())
                    assertThat(
                        index.resolve(
                            ProductLocalizationKeyIndex.entryValue(
                                entryName = entryName,
                                value = rawVariation.value_!!,
                            ),
                        ),
                    )
                        .isEqualTo(dbVariation.valueLocalizableStringId.uuid())
                }
            }
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `localizeWithIndex matches localize when dynamo has every translation`() {
        val productToken = createProduct()
        settingsMutator.writeSingleValue(DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016, false)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            seedFrenchTranslations(dbProduct.allIndexedEntities())

            val adapter = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
            val wireResult = adapter.toWireResult(dbProduct) as WireResult.DynamoLocalized
            val legacy = dbProduct.localize(wireResult.nonLocalized, adapter)

            assertThat(storedIndex(productToken)).isNotNull()
            assertThat(wireResult.message.name).isEqualTo("fr:${dbProduct.name}")
            assertThat(wireResult.message.variationMap?.entries?.map { it.name })
                .allSatisfy { assertThat(it).startsWith("fr:") }
            assertThat(wireResult.message.options.flatMap { option -> option.variations.map { it.value_ } })
                .allSatisfy { assertThat(it).startsWith("fr:") }
            assertThat(wireResult.message.customizations.map { it.instructions })
                .containsExactly("fr:Add your monogram")
            assertThat(wireResult.message.productInformation.map { it.fieldContent })
                .containsExactly("fr:100% stonewashed linen")
            assertThat(wireResult.message.attributeStrValues()).containsExactly("fr:$CARE_INSTRUCTIONS")
            assertThat(wireResult.message).isEqualTo(legacy)
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `localizeWithIndex matches localize when dynamo misses some translations`() {
        val productToken = createProduct()
        settingsMutator.writeSingleValue(DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016, false)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            // Leaves the variation values, customizations and product information to their fallbacks.
            seedFrenchTranslations(listOf(dbProduct) + dbProduct.variationMap.entries)

            val adapter = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
            val wireResult = adapter.toWireResult(dbProduct) as WireResult.DynamoLocalized
            val legacy = dbProduct.localize(wireResult.nonLocalized, adapter)

            assertThat(storedIndex(productToken)).isNotNull()
            assertThat(wireResult.message.name).isEqualTo("fr:${dbProduct.name}")
            assertThat(wireResult.message).isEqualTo(legacy)
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `empty dynamo customization instructions fall back like localize`() {
        val productToken = createProduct()
        settingsMutator.writeSingleValue(DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016, false)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            seedFrenchTranslations(dbProduct.allIndexedEntities()) { stringId, sourceText ->
                if (stringId.field == LocalizableField.PRODUCT_CUSTOMIZATIONS__INSTRUCTIONS) "" else "fr:$sourceText"
            }

            val adapter = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
            val wireResult = adapter.toWireResult(dbProduct) as WireResult.DynamoLocalized
            val legacy = dbProduct.localize(wireResult.nonLocalized, adapter)

            assertThat(storedIndex(productToken)).isNotNull()
            val crdbInstructions = dbProduct.getCustomizationsIncludingInactive().map {
                adapter.getDataForLocale(it)?.instructionsTranslation?.text
            }
            assertThat(crdbInstructions).containsExactly("fr:Add your monogram")
            assertThat(wireResult.message.customizations.map { it.instructions }).isEqualTo(crdbInstructions)
            assertThat(wireResult.message).isEqualTo(legacy)
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `a standalone option localizes from its product's index like localize`() {
        val productToken = createProduct()
        settingsMutator.writeSingleValue(DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016, false)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            seedFrenchTranslations(dbProduct.allIndexedEntities())
            val rawProduct = rawProduct(dbProduct)
            assertThat(storedIndex(productToken)).isNotNull()

            val adapter = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
            for (dbOption in dbProduct.getNonDeletedOptions()) {
                val rawOption = rawProduct.options.single { it.token == dbOption.token.id }

                val wiredOption = adapter.toWire(dbOption)

                assertThat(wiredOption.variations.map { it.value_ }).allSatisfy { assertThat(it).startsWith("fr:") }
                assertThat(wiredOption.displayName).startsWith("fr:")
                assertThat(wiredOption).isEqualTo(dbOption.localize(rawOption, adapter))
            }
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `a stale stored index is rebuilt when a lookup misses`() {
        val productToken = createProduct()
        settingsMutator.writeSingleValue(DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016, false)
        productIndexStore().putAll(
            mapOf(
                productToken to ProductLocalizationKeyIndex(
                    rootToken = productToken,
                    entries = LocalizationKeyIndexEntries(stringIds = mapOf()),
                ),
            ),
        )

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            seedFrenchTranslations(dbProduct.allIndexedEntities())

            val adapter = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
            val wireResult = adapter.toWireResult(dbProduct) as WireResult.DynamoLocalized

            assertThat(wireResult.message.name).isEqualTo("fr:${dbProduct.name}")
            assertThat(wireResult.message).isEqualTo(dbProduct.localize(wireResult.nonLocalized, adapter))
            val nameKey = ProductLocalizationKeyIndex.name
            assertThat(storedIndex(productToken)?.resolve(nameKey))
                .isEqualTo(dbProduct.nameLocalizableStringId.uuid())
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `an edited text attribute value resolves through the index built before the edit`() {
        val productToken = createProduct()
        settingsMutator.writeSingleValue(DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016, false)
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWireResult(dbProduct)
        }
        val indexBeforeEdit = storedIndex(productToken) as ProductLocalizationKeyIndex

        transactor.callPrimary { session ->
            val dbTextValue = ProductQueries.findByToken(session, productToken).textAttributeValue()
            dbTextValue.setStrValue(
                session = session,
                newStrValue = EDITED_CARE_INSTRUCTIONS,
                localeKey = LocaleKey.ENGLISH,
            )
            session.update(dbTextValue)
        }

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val dbTextValue = dbProduct.textAttributeValue()
            seedFrenchTranslations(listOf(dbTextValue))

            val adapter = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
            val wireResult = adapter.toWireResult(dbProduct) as WireResult.DynamoLocalized

            assertThat(indexBeforeEdit.resolve(dbTextValue.strValueKey()))
                .isEqualTo(dbTextValue.strValueLocalizableStringId.uuid())
            assertThat(wireResult.message.attributeStrValues()).containsExactly("fr:$EDITED_CARE_INSTRUCTIONS")
            assertThat(wireResult.message).isEqualTo(dbProduct.localize(wireResult.nonLocalized, adapter))
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `a stored index without the attribute value keys is rebuilt and the text value then resolves`() {
        val productToken = createProduct()
        settingsMutator.writeSingleValue(DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016, false)

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val builtIndex = buildIndex(dbProduct)
            val builtEntries = builtIndex.entries
            productIndexStore().putAll(
                mapOf(
                    productToken to ProductLocalizationKeyIndex(
                        rootToken = productToken,
                        entries = builtEntries.copy(
                            stringIds = builtEntries.stringIds
                                ?.minus(LocalizableField.PRODUCT_TAXONOMY_ATTRIBUTE_VALUES__STR_VALUE.name),
                        ),
                    ),
                ),
            )
            seedFrenchTranslations(dbProduct.allIndexedEntities())
            val dbTextValue = dbProduct.textAttributeValue()
            assertThat(storedIndex(productToken)?.resolve(dbTextValue.strValueKey())).isNull()

            val adapter = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
            val wireResult = adapter.toWireResult(dbProduct) as WireResult.DynamoLocalized

            assertThat(wireResult.message.attributeStrValues()).containsExactly("fr:$CARE_INSTRUCTIONS")
            assertThat(wireResult.message).isEqualTo(dbProduct.localize(wireResult.nonLocalized, adapter))
            assertThat(storedIndex(productToken)?.resolve(dbTextValue.strValueKey()))
                .isEqualTo(dbTextValue.strValueLocalizableStringId.uuid())
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `the engaged kill switch leaves the index store unused`() {
        settingsMutator.writeSingleValue(DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016, true)
        val productToken = createProduct()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            seedFrenchTranslations(dbProduct.allIndexedEntities())

            val adapter = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
            val wireResult = adapter.toWireResult(dbProduct) as WireResult.DynamoLocalized

            assertThat(indexStores.getValue(PRODUCT).isEnabled()).isFalse()
            assertThat(storedIndex(productToken)).isNull()
            assertThat(wireResult.message.name).isEqualTo("fr:${dbProduct.name}")
            assertThat(wireResult.message).isEqualTo(dbProduct.localize(wireResult.nonLocalized, adapter))
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `localizeWithIndex reads none of the tables the index stands in for on a wire cache and index hit`() {
        val productToken = createProduct(withTaxonomyAttributeValues = false)
        settingsMutator.writeSingleValue(DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016, false)
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            seedFrenchTranslations(dbProduct.allIndexedEntities())
            dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWireResult(dbProduct)
        }
        assertThat(storedIndex(productToken)).isNotNull()

        assertThat(indexedTableQueriesToLocalize(productToken)).isEmpty()

        // The legacy path reads the tables the index stands in for.
        settingsMutator.writeSingleValue(DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016, true)
        assertThat(indexedTableQueriesToLocalize(productToken)).isNotEmpty()
    }

    /** The queries of [INDEXED_TABLES] run to localize the product at [productToken] once it is loaded. */
    private fun indexedTableQueriesToLocalize(productToken: Token<PRODUCT>): List<String> {
        return transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            indexedTableQueryRecorder.record {
                dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWireResult(dbProduct)
            }
        }
    }

    private fun createProduct(withTaxonomyAttributeValues: Boolean = true): Token<PRODUCT> {
        val product = productBuilderProvider.get()
            .addVariations(null, linkedMapOf("Color" to listOf("Red", "Blue"), "Size" to listOf("Small", "Large")))
            .publishWithoutDefaultTaxonomyType()
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val attributeTokens = if (withTaxonomyAttributeValues) {
            val constrainedAttributeToken = serviceEventFixture.createTaxonomyAttribute(
                name = "Material",
                type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            ).token
            AttributeTokens(
                constrainedValue = serviceEventFixture.createTaxonomyAttributeValue(
                    value = "Cotton",
                    attributeToken = constrainedAttributeToken,
                ).token,
                textAttribute = serviceEventFixture.createTaxonomyAttribute(
                    name = "Care instructions",
                    type = TaxonomyAttributeType.TEXT,
                ).token,
                numericAttribute = serviceEventFixture.createTaxonomyAttribute(
                    name = "Thread count",
                    type = TaxonomyAttributeType.INTEGER,
                ).token,
            )
        } else {
            null
        }

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            productCustomizationFactory.create(
                session = session,
                dbProduct = dbProduct,
                productCustomization = ProductCustomization(
                    type = CustomizationType.LIST,
                    instructions = "Add your monogram",
                    fieldName = "Monogram",
                    allowedValues = listOf(
                        ProductCustomizationAllowedValue(value_ = "Gold"),
                        ProductCustomizationAllowedValue(value_ = "Silver"),
                    ),
                ),
                localeKey = LocaleKey.ENGLISH,
            )
            productInformationFactory.create(
                session = session,
                dbProduct = dbProduct,
                productInformation = ProductInformation(
                    fieldName = ProductInformation.FieldName.APPAREL_FABRIC_CONTENT,
                    fieldContent = "100% stonewashed linen",
                ),
                localeKey = LocaleKey.ENGLISH,
            )
            if (attributeTokens != null) {
                productTaxonomyAttributeValueFactory.createConstrainedProductTaxonomyAttributeValue(
                    session = session,
                    dbTaxonomyAttributeValue = TaxonomyAttributeValueQueries.findByToken(
                        session,
                        attributeTokens.constrainedValue,
                    ),
                    dbProduct = dbProduct,
                    source = ProductAttributeValueSource.BRAND_TAG,
                )
                productTaxonomyAttributeValueFactory.createStringProductTaxonomyAttributeValue(
                    session = session,
                    dbTaxonomyAttribute = TaxonomyAttributeQueries.findByToken(session, attributeTokens.textAttribute),
                    dbProduct = dbProduct,
                    stringValue = CARE_INSTRUCTIONS,
                    source = ProductAttributeValueSource.BRAND_TAG,
                    localeKey = LocaleKey.ENGLISH,
                )
                productTaxonomyAttributeValueFactory.createNumericProductTaxonomyAttributeValue(
                    session = session,
                    dbTaxonomyAttribute = TaxonomyAttributeQueries.findByToken(
                        session,
                        attributeTokens.numericAttribute,
                    ),
                    dbProduct = dbProduct,
                    integerValue = THREAD_COUNT,
                    source = ProductAttributeValueSource.BRAND_TAG,
                )
            }
        }
        return productToken
    }

    private fun createConstrainedTaxonomyAttributeValue(
        attributeName: String,
        value: String,
    ): TaxonomyAttributeValueEvent {
        val attributeToken = serviceEventFixture.createTaxonomyAttribute(
            name = attributeName,
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
        ).token
        return serviceEventFixture.createTaxonomyAttributeValue(
            value = value,
            attributeToken = attributeToken,
            valueLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
    }

    private fun DbCatalogProduct.setTaxonomyType(session: WriteSession, dbTaxonomyType: DbCatalogTaxonomyType?) {
        updateTaxonomyTypeAndNonReturnableReason(
            session = session,
            dbTaxonomyType = dbTaxonomyType,
            nonReturnableReason = nonReturnableReason,
            nonResellableReason = nonResellableReason,
        )
    }

    private fun attributeNameKey(attributeToken: Token<TokenType.TAXONOMY_ATTRIBUTE>): LocalizationKey {
        return LocalizationKey(LocalizableField.TAXONOMY_ATTRIBUTES__NAME, attributeToken.id)
    }

    private fun attributeValueKey(valueToken: Token<TokenType.TAXONOMY_ATTRIBUTE_VALUE>): LocalizationKey {
        return LocalizationKey(LocalizableField.TAXONOMY_ATTRIBUTE_VALUES__VALUE, valueToken.id)
    }

    private fun buildIndex(dbProduct: DbCatalogProduct): ProductLocalizationKeyIndex {
        return ProductLocalizationKeyIndex(
            rootToken = dbProduct.token,
            entries = dbProduct.buildLocalizationKeyIndex(LocalizationKeyIndexBuilder(extractor)).build(),
        )
    }

    private fun DbCatalogProduct.textAttributeValue(): DbCatalogProductTaxonomyAttributeValue {
        return getTaxonomyAttributeValues(includeDeleted = false).single { it.strValue != null }
    }

    private fun DbCatalogProductTaxonomyAttributeValue.strValueKey(): LocalizationKey {
        return ProductLocalizationKeyIndex.attributeValueStrValue(
            attributeToken = taxonomyAttributeToken.id,
            valueToken = taxonomyAttributeValueToken?.id,
        )
    }

    private fun Product.attributeStrValues(): List<String> {
        return attributeValues.flatMap { it.values }.mapNotNull { it.strValue }
    }

    private fun LocalizableStringIdentifier?.uuid(): UUID? = this?.value

    private fun rawProduct(dbProduct: DbCatalogProduct): Product {
        val adapter: WireAdapter = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
        return (adapter.toWireResult(dbProduct) as WireResult.DynamoLocalized).nonLocalized
    }

    private fun storedIndex(productToken: Token<PRODUCT>): LocalizationKeyIndex? {
        return indexStores.getValue(PRODUCT).getAll(listOf(productToken))[productToken]
    }

    @Suppress("UNCHECKED_CAST")
    private fun productIndexStore(): LocalizationKeyIndexStore<ProductLocalizationKeyIndex> {
        return indexStores.getValue(PRODUCT) as LocalizationKeyIndexStore<ProductLocalizationKeyIndex>
    }

    private fun LocalizationKeyIndex.resolve(key: LocalizationKey): UUID? {
        return entries.stringId(rootEntityId = rootToken.id, key = key)?.stringId
    }

    private fun DbCatalogProduct.allIndexedEntities(): List<DynamoLocalizable> {
        val customizations = getCustomizationsIncludingInactive()
        return listOf(this) +
            variationMap.entries +
            variationMap.entries.flatMap { it.valueEntries } +
            customizations +
            customizations.flatMap { it.allowedValues } +
            getProductInformation() +
            getTaxonomyAttributeValues(includeDeleted = false)
    }

    private fun seedFrenchTranslations(
        entities: List<DynamoLocalizable>,
        frenchText: (LocalizableStringId, String) -> String = { _, sourceText -> "fr:$sourceText" },
    ) {
        for (entity in entities) {
            for ((stringId, sourceText) in extractor.extract(entity)) {
                localizationDataWriter.createOrUpdateTranslation(
                    stringId = stringId,
                    sourceText = sourceText,
                    sourceLocale = LocaleKey.ENGLISH,
                    translation = Translation(
                        text = frenchText(stringId, sourceText),
                        source = TranslationSource.FAKE,
                        locale = LocaleKey.FRENCH,
                        state = State.TRANSLATED,
                        createdAt = clock.currentInstant(),
                        updatedAt = clock.currentInstant(),
                    ),
                )
            }
        }
    }
}

private class AttributeTokens(
    val constrainedValue: Token<TokenType.TAXONOMY_ATTRIBUTE_VALUE>,
    val textAttribute: Token<TokenType.TAXONOMY_ATTRIBUTE>,
    val numericAttribute: Token<TokenType.TAXONOMY_ATTRIBUTE>,
)

/** Records queries that read [INDEXED_TABLES], while recording. */
private class IndexedTableQueryRecorder : QueryInterceptor {
    private val indexedTablePattern = Regex(
        "\\b(from|join) \"?(${INDEXED_TABLES.joinToString("|")})\"? ",
        RegexOption.IGNORE_CASE,
    )

    @Volatile
    private var recorded: MutableList<String>? = null

    fun record(block: () -> Unit): List<String> {
        val queries = CopyOnWriteArrayList<String>()
        recorded = queries
        try {
            block()
        } finally {
            recorded = null
        }
        return queries
    }

    override fun beforeQueryRun(beforeQueryRunParam: BeforeQueryRunParam) {
        val sql = beforeQueryRunParam.originalSql
        if (indexedTablePattern.containsMatchIn(sql)) {
            recorded?.add(sql)
        }
    }
}

/**
 * The tables a product's localization key index stands in for: its localizable children, and its own localized data,
 * which a Dynamo-translated product reads only for a field without a string id.
 */
private val INDEXED_TABLES = listOf(
    "products_localized_data",
    "product_variation_maps",
    "product_variation_map_entries",
    "product_variation_map_entry_values",
    "product_options",
    "product_option_variations",
    "product_customizations",
    "product_customization_allowed_values",
    "product_information",
)

private val indexedTableQueryRecorder = IndexedTableQueryRecorder()
