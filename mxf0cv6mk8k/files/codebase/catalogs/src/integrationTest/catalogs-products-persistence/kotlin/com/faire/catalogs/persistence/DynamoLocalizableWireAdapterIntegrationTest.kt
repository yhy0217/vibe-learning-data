package com.faire.catalogs.persistence

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.entities.DbCatalogProductInformation
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntryValue
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.TaxonomyAttributeQueries
import com.faire.catalogs.persistence.queries.TaxonomyAttributeValueQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Descriptions.MAX_PRODUCT_DESCRIPTION_LENGTH
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.cache.LocaleSpecificWireAdapter
import com.faire.core.cache.WireResult
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getStyleName
import com.faire.core.protos.isSize
import com.faire.core.time.TestClock
import com.faire.localization.DynamoLocalizable
import com.faire.localization.LocaleKey
import com.faire.localization.Translation.State
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createTaxonomyAttribute
import com.faire.products.taxonomy.createTaxonomyAttributeLocalizedData
import com.faire.products.taxonomy.createTaxonomyAttributeValue
import com.faire.products.taxonomy.createTaxonomyAttributeValueLocalizedData
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.products.taxonomy.createTaxonomyTypeLocalizedData
import com.faire.proto.data.Product
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.data.TaxonomyType
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.localization.Translation as ReplicatedTranslation

// From src/integrationTest/resources/catalogs_products_persistence_integration_test_strings.
private const val NOT_RETURNABLE_FOOD_MESSAGE = "Food items are not returnable"

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class DynamoLocalizableWireAdapterIntegrationTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory

    @Inject
    private lateinit var localeSpecificWireAdapterFactory: LocaleSpecificWireAdapter.Factory

    @Inject
    private lateinit var localizationDataWriter: LocalizationDataWriter

    @Inject
    private lateinit var extractor: LocalizableStringExtractor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Inject
    private lateinit var productTaxonomyAttributeValueFactory: DbCatalogProductTaxonomyAttributeValue.Factory

    @Inject
    private lateinit var productCustomizationFactory: DbCatalogProductCustomization.Factory

    @Inject
    private lateinit var productInformationFactory: DbCatalogProductInformation.Factory

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `toWire applies dynamo translations`() {
        val product = productBuilderProvider.get()
            .addVariations("Color", "Red", "Blue")
            .build(brand)

        val productToken = product.token!!.toToken<PRODUCT>()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)

            val stringIds = extractor.extract(dbProduct)
            for ((stringId, sourceText) in stringIds) {
                localizationDataWriter.createOrUpdateTranslation(
                    stringId = stringId,
                    sourceText = sourceText,
                    sourceLocale = LocaleKey.ENGLISH,
                    translation = Translation(
                        text = "fr:$sourceText",
                        source = TranslationSource.FAKE,
                        locale = LocaleKey.FRENCH,
                        state = State.TRANSLATED,
                        createdAt = clock.currentInstant(),
                        updatedAt = clock.currentInstant(),
                    ),
                )
            }

            val adapter = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
            val wiredProduct = adapter.toWire(dbProduct)

            assertThat(wiredProduct.name).isEqualTo("fr:${dbProduct.name}")
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `toWire falls back to hibernate translations when dynamo has no translations`() {
        val product = productBuilderProvider.get()
            .addVariations("Color", "Red")
            .build(brand)

        val productToken = product.token!!.toToken<PRODUCT>()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)

            val adapter = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
            val wiredProduct = adapter.toWire(dbProduct)

            val legacyAdapter = localeSpecificWireAdapterFactory.create(LocaleKey.FRENCH)
            val legacyProduct = legacyAdapter.toWire(dbProduct)

            assertThat(wiredProduct.name).isEqualTo(legacyProduct.name)
            assertThat(wiredProduct.description).isEqualTo(legacyProduct.description)
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `toWire truncates an over-long dynamo-translated description to the max length`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val stringId = extractor.getStringId(dbProduct, DbCatalogProduct::description)!!
            localizationDataWriter.createOrUpdateTranslation(
                stringId = stringId,
                sourceText = dbProduct.description!!,
                sourceLocale = LocaleKey.ENGLISH,
                translation = Translation(
                    text = "d".repeat(MAX_PRODUCT_DESCRIPTION_LENGTH + 500),
                    source = TranslationSource.FAKE,
                    locale = LocaleKey.FRENCH,
                    state = State.TRANSLATED,
                    createdAt = clock.currentInstant(),
                    updatedAt = clock.currentInstant(),
                ),
            )

            val adapter = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
            val wiredProduct = adapter.toWire(dbProduct)

            assertThat(wiredProduct.description).hasSize(MAX_PRODUCT_DESCRIPTION_LENGTH)
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `toWire truncates an over-long proto fallback description to the max length when dynamo has no translation`() {
        val product = productBuilderProvider.get()
            .setDescription("d".repeat(MAX_PRODUCT_DESCRIPTION_LENGTH + 500))
            .build(brand)

        val productToken = product.token!!.toToken<PRODUCT>()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)

            val adapter = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
            val wiredProduct = adapter.toWire(dbProduct)

            assertThat(wiredProduct.description).hasSize(MAX_PRODUCT_DESCRIPTION_LENGTH)
        }
    }

    /**
     * Taxonomy definitions are backend-owned and carry no Dynamo translations, so the Dynamo path
     * caches them through the raw adapter (whose getDataForLocale is always null) and has to re-read
     * the Hibernate translation during localize. Asserting the French text directly, not just parity
     * with the legacy path, since parity alone would also hold if both paths returned raw English.
     */
    @Test
    @RunJobs([TRANSLATIONS])
    fun `toWire localizes taxonomy type`() {
        val taxonomyTypeToken = tokenGenerator.generateToken<TAXONOMY_TYPE>(TAXONOMY_TYPE)
        serviceEventFixture.createTaxonomyType(
            token = taxonomyTypeToken,
            name = "Candles",
            groupName = "Home",
            deleted = false,
        )
        serviceEventFixture.createTaxonomyTypeLocalizedData(
            taxonomyTypeToken = taxonomyTypeToken,
            localeKey = LocaleKey.FRENCH,
            nameTranslation = ReplicatedTranslation.userProvided("Bougies"),
            groupNameTranslation = ReplicatedTranslation.userProvided("Maison"),
        )

        val product = productBuilderProvider.get()
            .setTaxonomyType(TaxonomyType(token = taxonomyTypeToken.id))
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)

            val wiredProduct = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbProduct)
            val legacyProduct = localeSpecificWireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbProduct)

            assertThat(wiredProduct.taxonomyType?.name).isEqualTo("Bougies")
            assertThat(wiredProduct.taxonomyType?.groupName).isEqualTo("Maison")
            // toWire derives cleanName from the name translation, so localize must agree.
            assertThat(wiredProduct.taxonomyType?.cleanName).isEqualTo("Bougies")
            assertThat(wiredProduct.taxonomyType).isEqualTo(legacyProduct.taxonomyType)
        }
    }

    /**
     * Companion to the taxonomy-type case above, for the two definition-derived fields reached
     * through a product's attribute values: the attribute's own name, and the canonical value on the
     * taxonomy attribute value (distinct from the sibling strValue, which is brand-supplied and does
     * have a Dynamo leg).
     */
    @Test
    @RunJobs([TRANSLATIONS])
    fun `toWire localizes taxonomy attribute and value`() {
        val attributeToken = serviceEventFixture.createTaxonomyAttribute(
            name = "Material",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        ).token
        serviceEventFixture.createTaxonomyAttributeLocalizedData(
            token = attributeToken,
            localeKey = LocaleKey.FRENCH,
            nameTranslation = ReplicatedTranslation.userProvided("Matériau"),
            tooltipTranslation = ReplicatedTranslation.userProvided("Info-bulle"),
        )
        val attributeValueToken = serviceEventFixture.createTaxonomyAttributeValue(
            value = "Cotton",
            attributeToken = attributeToken,
        ).token
        serviceEventFixture.createTaxonomyAttributeValueLocalizedData(
            token = attributeValueToken,
            localeKey = LocaleKey.FRENCH,
            valueTranslation = ReplicatedTranslation.userProvided("Coton"),
        )

        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        transactor.callPrimary { session ->
            productTaxonomyAttributeValueFactory.createConstrainedProductTaxonomyAttributeValue(
                session = session,
                dbTaxonomyAttributeValue = TaxonomyAttributeValueQueries.findByToken(session, attributeValueToken),
                dbProduct = ProductQueries.findByToken(session, productToken),
                source = ProductAttributeValueSource.BRAND_TAG,
            )
        }

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)

            val wiredProduct = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbProduct)
            val legacyProduct = localeSpecificWireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbProduct)

            val wiredAttributeValues = wiredProduct.attributeValues.single()
            assertThat(wiredAttributeValues.attribute?.name).isEqualTo("Matériau")
            assertThat(wiredAttributeValues.values.single().value_).isEqualTo("Coton")
            assertThat(wiredProduct.attributeValues).isEqualTo(legacyProduct.attributeValues)
        }
    }

    /**
     * `nonReturnableReasonData` is built by the string translator in `toWire`, which for a Dynamo-localized
     * product runs against the raw adapter's no-op translator and yields resource keys; `localize`
     * re-derives it against the user's locale. Asserted in English because
     * [FakeExplicitLocaleStringTranslator] only translates English-family locales, so a non-English
     * assertion cannot tell a real translation from the key.
     */
    @Test
    @RunJobs([TRANSLATIONS])
    fun `toWire re-derives the non-returnable reason message`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()

        transactor.callPrimary { session ->
            ProductQueries.findByToken(session, productToken)
                .updateNonReturnableReason(Product.NonReturnableReason.FOOD)
        }

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)

            val wiredProduct = dynamoLocalizableWireAdapterFactory.create(LocaleKey.ENGLISH).toWire(dbProduct)

            assertThat(wiredProduct.nonReturnableReasonData?.defaultMessage)
                .describedAs("the raw pass's no-op translator must not reach the wired proto")
                .isEqualTo(NOT_RETURNABLE_FOOD_MESSAGE)
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `toWire re-derives styleGroups from the localized option variations`() {
        val productToken = createProductWithStyleAndSizeOptions()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            seedFrenchVariationMapTranslations(session, dbProduct)

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbProduct)

            assertThat(wired.styleGroups.keys).containsExactlyInAnyOrder("fr:Red", "fr:Blue")
            val optionsByToken = wired.options.associateBy { it.token!! }
            for ((styleName, styleGroup) in wired.styleGroups) {
                val styleOptions = styleGroup.optionTokens.map { optionsByToken.getValue(it) }
                assertThat(styleOptions.map { it.getStyleName() }).containsOnly(styleName)
                assertThat(styleOptions.map { it.variations.single { variation -> variation.isSize() }.value_ })
                    .containsExactly("fr:Small", "fr:Large")
                assertThat(styleGroup.styleVariations)
                    .containsExactlyElementsOf(styleOptions.first().variations.filter { !it.isSize() })
            }
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `toWire derives a style group's selling method from the localized sibling options`() {
        val productToken = createProductWithStyleAndSizeOptions()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val lastRedOption = dbProduct.getNonDeletedOptions()
                .sortedWith(compareBy<DbCatalogProductOption> { it.createdAt.millis }.thenBy { it.id })
                .last { option -> option.getOrderedVariations().any { it.value == "Red" } }
            lastRedOption.orderability.soldInPrePacks = true
            session.update(lastRedOption)
            seedFrenchVariationMapTranslations(session, dbProduct)

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbProduct)

            assertThat(wired.styleGroups.getValue("fr:Red").sellingMethod).isEqualTo(Product.SellingMethod.PREPACK)
            assertThat(wired.styleGroups.getValue("fr:Blue").sellingMethod).isEqualTo(Product.SellingMethod.CASE)
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `toWire keeps the brand's size order when a size value has a hibernate translation`() {
        val productToken = createProductWithStyleAndSizeOptions()
        transactor.callPrimary { session ->
            val largeValue = ProductQueries.findByToken(session, productToken).variationMap.entries
                .single { it.type == ProductVariationType.SIZE }
                .valueEntries
                .single { it.value == "Large" }
            DbCatalogProductVariationMapEntryValue.DbLocalizedData.create(
                session = session,
                mapEntryValue = largeValue,
                localeKey = LocaleKey.SPANISH,
                valueTranslation = ReplicatedTranslation("Grande", State.TRANSLATED),
            )
        }

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)

            val wired = dynamoLocalizableWireAdapterFactory.create(LocaleKey.SPANISH).toWire(dbProduct)

            val optionsByToken = wired.options.associateBy { it.token!! }
            assertThat(wired.styleGroups.values).allSatisfy { styleGroup ->
                assertThat(
                    styleGroup.optionTokens
                        .map { optionsByToken.getValue(it).variations.single { variation -> variation.isSize() }.value_ },
                ).containsExactly("Small", "Grande")
            }
        }
    }

    /**
     * A cached raw proto can list child entities in a different order from the entity it is later
     * localized against, e.g. a proto wired inside a write transaction and an entity freshly loaded
     * on read. Reversing every child list in the raw proto guarantees that mismatch against the
     * entity it was wired from, so each child has to resolve its own translation by identity.
     */
    @Test
    @RunJobs([TRANSLATIONS])
    fun `localize resolves child entities by identity rather than position`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val materialAttributeToken = serviceEventFixture.createTaxonomyAttribute(
            name = "Material",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        ).token
        val materialValueTokens = listOf("Cotton", "Linen").map { value ->
            createFrenchTaxonomyAttributeValue(attributeToken = materialAttributeToken, value = value)
        }
        val lengthAttributeToken = serviceEventFixture.createTaxonomyAttribute(
            name = "Length",
            type = TaxonomyAttributeType.INTEGER,
        ).token

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            for (instructions in listOf("Add your monogram", "Pick a thread colour")) {
                productCustomizationFactory.create(
                    session = session,
                    dbProduct = dbProduct,
                    productCustomization = ProductCustomization(instructions = instructions),
                    localeKey = LocaleKey.ENGLISH,
                )
            }
            for ((fieldName, fieldContent) in listOf(
                ProductInformation.FieldName.APPAREL_FABRIC_CONTENT to "100% stonewashed linen",
                ProductInformation.FieldName.FOOD_AND_BEVERAGE_INGREDIENTS to "Linen, cotton thread",
            )) {
                productInformationFactory.create(
                    session = session,
                    dbProduct = dbProduct,
                    productInformation = ProductInformation(fieldName = fieldName, fieldContent = fieldContent),
                    localeKey = LocaleKey.ENGLISH,
                )
            }
            for (valueToken in materialValueTokens) {
                productTaxonomyAttributeValueFactory.createConstrainedProductTaxonomyAttributeValue(
                    session = session,
                    dbTaxonomyAttributeValue = TaxonomyAttributeValueQueries.findByToken(session, valueToken),
                    dbProduct = dbProduct,
                    source = ProductAttributeValueSource.BRAND_TAG,
                )
            }
            productTaxonomyAttributeValueFactory.createNumericProductTaxonomyAttributeValue(
                session = session,
                dbTaxonomyAttribute = TaxonomyAttributeQueries.findByToken(session, lengthAttributeToken),
                dbProduct = dbProduct,
                integerValue = 7L,
                source = ProductAttributeValueSource.BRAND_TAG,
            )
        }

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            dbProduct.getCustomizationsIncludingInactive().forEach { seedFrenchTranslations(it) }
            dbProduct.getProductInformation().forEach { seedFrenchTranslations(it) }

            val adapter = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
            val wireResult = adapter.toWireResult(dbProduct) as WireResult.DynamoLocalized
            val expected = wireResult.message
            val localizedFromReversed = dbProduct.localize(wireResult.nonLocalized.withReversedChildren(), adapter)

            assertThat(expected.customizations.map { it.instructions })
                .containsExactlyInAnyOrder("fr:Add your monogram", "fr:Pick a thread colour")
            assertThat(expected.productInformation.map { it.fieldContent })
                .containsExactlyInAnyOrder("fr:100% stonewashed linen", "fr:Linen, cotton thread")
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
    @RunJobs([TRANSLATIONS])
    fun `localize resolves options by token rather than position`() {
        val productToken = createProductWithStyleAndSizeOptions()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            seedFrenchVariationMapTranslations(session, dbProduct)

            val adapter = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
            val wireResult = adapter.toWireResult(dbProduct) as WireResult.DynamoLocalized
            val expected = wireResult.message
            val localizedFromReversed = dbProduct.localize(wireResult.nonLocalized.withReversedChildren(), adapter)

            assertThat(expected.options).hasSize(4)
            assertThat(localizedFromReversed.options).containsExactlyInAnyOrderElementsOf(expected.options)
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `toWire list applies dynamo translations to all entities`() {
        val product1 = productBuilderProvider.get().addVariations("Color", "Red").build(brand)
        val product2 = productBuilderProvider.get().addVariations("Size", "Small").build(brand)

        val productToken1 = product1.token!!.toToken<PRODUCT>()
        val productToken2 = product2.token!!.toToken<PRODUCT>()

        transactor.callPrimary { session ->
            val dbProduct1 = ProductQueries.findByToken(session, productToken1)
            val dbProduct2 = ProductQueries.findByToken(session, productToken2)
            seedFrenchTranslations(dbProduct1)
            seedFrenchTranslations(dbProduct2)

            val adapter = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH)
            val wired = adapter.toWire(listOf(dbProduct1, dbProduct2))

            assertThat(wired.map { it.name })
                .containsExactly("fr:${dbProduct1.name}", "fr:${dbProduct2.name}")
        }
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `toWire localizes a standalone option from dynamo`() {
        val product = productBuilderProvider.get()
            .addVariations("Color", "Red", "Blue")
            .build(brand)

        val productToken = product.token!!.toToken<PRODUCT>()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            seedDynamoVariationTranslations(session, dbProduct)
            val dbOption = dbProduct.getNonDeletedOptions().single { it.getNameFromVariations() == "Red" }

            val wiredOption = dynamoLocalizableWireAdapterFactory.create(LocaleKey.FRENCH).toWire(dbOption)

            assertThat(wiredOption.variations.map { it.name to it.value_ })
                .containsExactly("dynamo:Color" to "dynamo:Red")
            assertThat(wiredOption.displayName).isEqualTo("dynamo:Red")
        }
    }

    private fun createFrenchTaxonomyAttributeValue(
        attributeToken: Token<TAXONOMY_ATTRIBUTE>,
        value: String,
    ): Token<TAXONOMY_ATTRIBUTE_VALUE> {
        val valueToken = serviceEventFixture.createTaxonomyAttributeValue(
            value = value,
            attributeToken = attributeToken,
        ).token
        serviceEventFixture.createTaxonomyAttributeValueLocalizedData(
            token = valueToken,
            localeKey = LocaleKey.FRENCH,
            valueTranslation = ReplicatedTranslation.userProvided("fr:$value"),
        )
        return valueToken
    }

    private fun createProductWithStyleAndSizeOptions(): Token<PRODUCT> {
        val product = productBuilderProvider.get()
            .addVariations(null, linkedMapOf("Color" to listOf("Red", "Blue"), "Size" to listOf("Small", "Large")))
            .build(brand)
        return product.token!!.toToken()
    }

    private fun seedFrenchVariationMapTranslations(session: WriteSession, dbProduct: DbCatalogProduct) {
        for (entry in dbProduct.variationMap.entries) {
            seedFrenchTranslations(entry)
            entry.valueEntries.forEach { seedFrenchTranslations(it) }
        }
    }

    private fun seedFrenchTranslations(entity: DynamoLocalizable) {
        for ((stringId, sourceText) in extractor.extract(entity)) {
            localizationDataWriter.createOrUpdateTranslation(
                stringId = stringId,
                sourceText = sourceText,
                sourceLocale = LocaleKey.ENGLISH,
                translation = Translation(
                    text = "fr:$sourceText",
                    source = TranslationSource.FAKE,
                    locale = LocaleKey.FRENCH,
                    state = State.TRANSLATED,
                    createdAt = clock.currentInstant(),
                    updatedAt = clock.currentInstant(),
                ),
            )
        }
    }

    private fun seedDynamoVariationTranslations(session: WriteSession, dbProduct: DbCatalogProduct) {
        val entities = dbProduct.variationMap.entries.flatMap { entry ->
            listOf<DynamoLocalizable>(entry) + entry.valueEntries
        }
        for (entity in entities) {
            for ((stringId, sourceText) in extractor.extract(entity)) {
                localizationDataWriter.createOrUpdateTranslation(
                    stringId = stringId,
                    sourceText = sourceText,
                    sourceLocale = LocaleKey.ENGLISH,
                    translation = Translation(
                        text = "dynamo:$sourceText",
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

private fun Product.withReversedChildren(): Product {
    return copy(
        customizations = customizations.reversed(),
        productInformation = productInformation.reversed(),
        attributeValues = attributeValues.reversed().map { group -> group.copy(values = group.values.reversed()) },
        options = options.reversed(),
    )
}
