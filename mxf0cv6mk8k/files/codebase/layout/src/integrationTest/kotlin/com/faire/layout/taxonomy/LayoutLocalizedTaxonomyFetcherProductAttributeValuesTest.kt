package com.faire.layout.taxonomy

import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.layout.FailableLocalizationDataAccessor
import com.faire.layout.LayoutServiceSetting
import com.faire.layout.TaxonomyTranslationSeeder
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbTaxonomyAttribute
import com.faire.layout.persistence.DbTaxonomyAttributeValue
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductAttributeValueSource.ADMIN_DELETE_TAG
import com.faire.proto.data.ProductAttributeValueSource.GPT_TAG
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric.Labels
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric.Root
import com.faire.taxonomy.metrics.TaxonomyLegacyLocalizedDataReadMetric.Site
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.Hibernate
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource

private const val ENGLISH_NAME = "Color"
private const val ENGLISH_VALUE = "Red"
private const val CRDB_NAME = "Couleur CRDB"
private const val CRDB_VALUE = "Rouge CRDB"
private const val DYNAMO_NAME = "Couleur Dynamo"
private const val DYNAMO_VALUE = "Rouge Dynamo"
private const val OPTED_IN_BUCKET = "overrideAsTrue"

@MiskTest(startService = true)
@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.TAXONOMY)
internal class LayoutLocalizedTaxonomyFetcherProductAttributeValuesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var fetcher: LayoutLocalizedTaxonomyFetcher

    @Inject
    private lateinit var localizationDataAccessor: FailableLocalizationDataAccessor

    @Inject
    private lateinit var taxonomyTranslationSeeder: TaxonomyTranslationSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `groups brand tagged values by attribute and maps the attribute fields`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            dataSource = TaxonomyAttribute.DataSource.BRAND,
            displayOnProductPage = true,
            displayAsPill = true,
            maxNumberOfValues = 3L,
        )
        val red = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Color", value = "Red")
        val blue = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Color", value = "Blue")
        createBrandTaggedValue(product.token, brand.token, colorAttribute.token, red.token)
        createBrandTaggedValue(product.token, brand.token, colorAttribute.token, blue.token)

        val result = getProductTaxonomyAttributeValues(product.token)

        assertThat(result).hasSize(1)
        with(result.single()) {
            val taxonomyAttribute = attribute!!
            assertThat(taxonomyAttribute.token).isEqualTo(colorAttribute.token.id)
            assertThat(taxonomyAttribute.slug).isEqualTo("ta-color")
            assertThat(taxonomyAttribute.name).isEqualTo("Color")
            assertThat(taxonomyAttribute.type).isEqualTo(TaxonomyAttributeType.SELECT_CONSTRAINED_STRING)
            assertThat(taxonomyAttribute.displayOnProductPage).isTrue()
            assertThat(taxonomyAttribute.displayAsPill).isTrue()
            assertThat(taxonomyAttribute.maxNumberOfValues).isEqualTo(3L)
            assertThat(values.map { it.value_ }).containsExactlyInAnyOrder("Red", "Blue")
            assertThat(values.map { it.token }).containsExactlyInAnyOrder(red.token.id, blue.token.id)
        }
    }

    @Test
    fun `orders values by the constrained value sequence`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        )
        val blue = testSetupHelper.createTaxonomyAttributeValue(
            attributeName = "Color",
            value = "Blue",
            sequence = 2,
        )
        val red = testSetupHelper.createTaxonomyAttributeValue(
            attributeName = "Color",
            value = "Red",
            sequence = 1,
        )
        createBrandTaggedValue(product.token, brand.token, colorAttribute.token, blue.token)
        createBrandTaggedValue(product.token, brand.token, colorAttribute.token, red.token)

        val result = getProductTaxonomyAttributeValues(product.token)

        assertThat(result.single().values.map { it.value_ }).containsExactly("Red", "Blue")
    }

    @Test
    fun `keeps values whose taxonomy attribute or constrained value was deleted afterwards`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val deletedAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Material",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            deleted = true,
        )
        val cotton = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Material", value = "Cotton")
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        )
        val deletedRed = testSetupHelper.createTaxonomyAttributeValue(
            attributeName = "Color",
            value = "Red",
            deleted = true,
        )
        createBrandTaggedValue(product.token, brand.token, deletedAttribute.token, cotton.token)
        createBrandTaggedValue(product.token, brand.token, colorAttribute.token, deletedRed.token)

        val result = getProductTaxonomyAttributeValues(product.token)

        assertThat(result.flatMap { it.values }.map { it.value_ })
            .containsExactlyInAnyOrder("Cotton", "Red")
        assertThat(result.map { it.attribute!!.name }).containsExactlyInAnyOrder("Material", "Color")
    }

    @Test
    fun `excludes values whose source is not a brand tag`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        )
        val red = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Color", value = "Red")
        val blue = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Color", value = "Blue")
        val green = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Color", value = "Green")
        createBrandTaggedValue(product.token, brand.token, colorAttribute.token, red.token)
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = colorAttribute.token,
            taxonomyAttributeValueToken = blue.token,
            source = GPT_TAG,
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = colorAttribute.token,
            taxonomyAttributeValueToken = green.token,
            source = ADMIN_DELETE_TAG,
        )

        val result = getProductTaxonomyAttributeValues(product.token)

        assertThat(result.single().values.map { it.value_ }).containsExactly("Red")
    }

    @Test
    fun `excludes deleted values`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        )
        val red = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Color", value = "Red")
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = colorAttribute.token,
            taxonomyAttributeValueToken = red.token,
            deleted = true,
        )

        assertThat(getProductTaxonomyAttributeValues(product.token)).isEmpty()
    }

    @Test
    fun `returns free form string values without a constrained value token`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val ingredientsAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Ingredients",
            type = TaxonomyAttributeType.LONG_STRING,
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = ingredientsAttribute.token,
            strValue = "Cocoa, sugar",
        )

        with(getProductTaxonomyAttributeValues(product.token).single().values.single()) {
            assertThat(strValue).isEqualTo("Cocoa, sugar")
            assertThat(token).isNull()
            assertThat(value_).isNull()
        }
    }

    @Test
    fun `prefers localized attribute name and value for the requested locale`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        )
        val red = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Color", value = "Red")
        createBrandTaggedValue(product.token, brand.token, colorAttribute.token, red.token)
        testSetupHelper.createTaxonomyAttributeLocalizedData(
            localeKey = LocaleKey.FRENCH,
            taxonomyAttributeToken = colorAttribute.token,
            name = "Couleur",
        )
        testSetupHelper.createTaxonomyAttributeValueLocalizedData(
            localeKey = LocaleKey.FRENCH,
            taxonomyAttributeValueToken = red.token,
            value = "Rouge",
        )

        val localized = transactor.callReplicaReadOnly { session ->
            fetcher.fetchProductTaxonomyAttributeValues(
                session = session,
                productTokens = listOf(product.token),
                localeKey = LocaleKey.FRENCH,
            )[product.token].orEmpty().single()
        }

        with(localized) {
            assertThat(englishAttributeName).isEqualTo("Color")
            assertThat(attributeValues.attribute!!.name).isEqualTo("Couleur")
            assertThat(attributeValues.values.single().value_).isEqualTo("Rouge")
        }
    }

    @Test
    fun `reads localized attribute name and value for regional English locales such as en-GB`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        )
        val gray = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Color", value = "Gray")
        createBrandTaggedValue(product.token, brand.token, colorAttribute.token, gray.token)
        testSetupHelper.createTaxonomyAttributeLocalizedData(
            localeKey = LocaleKey.ENGLISH_GB,
            taxonomyAttributeToken = colorAttribute.token,
            name = "Colour",
        )
        testSetupHelper.createTaxonomyAttributeValueLocalizedData(
            localeKey = LocaleKey.ENGLISH_GB,
            taxonomyAttributeValueToken = gray.token,
            value = "Grey",
        )

        val result = transactor.callReplicaReadOnly { session ->
            val values = fetcher.fetchProductTaxonomyAttributeValues(
                session = session,
                productTokens = listOf(product.token),
                localeKey = LocaleKey.ENGLISH_GB,
            )[product.token].orEmpty().map { it.attributeValues }
            val loadedAttribute = session.getByToken(DbTaxonomyAttribute::class, colorAttribute.token)!!
            val loadedValue = session.getByToken(DbTaxonomyAttributeValue::class, gray.token)!!
            assertThat(Hibernate.isInitialized(loadedAttribute.localizedData)).isTrue()
            assertThat(Hibernate.isInitialized(loadedValue.localizedData)).isTrue()
            values
        }

        with(result.single()) {
            assertThat(attribute!!.name).isEqualTo("Colour")
            assertThat(values.single().value_).isEqualTo("Grey")
        }
    }

    @ParameterizedTest
    @MethodSource(TaxonomyTranslationSeeder.ENTITY_READ_LOCALES)
    fun `skips localized data reads for base English and pseudo-locales`(localeKey: LocaleKey) {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        )
        val gray = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Color", value = "Gray")
        createBrandTaggedValue(product.token, brand.token, colorAttribute.token, gray.token)
        testSetupHelper.createTaxonomyAttributeLocalizedData(
            localeKey = LocaleKey.ENGLISH,
            taxonomyAttributeToken = colorAttribute.token,
            name = "Localized Color",
        )
        testSetupHelper.createTaxonomyAttributeValueLocalizedData(
            localeKey = LocaleKey.ENGLISH,
            taxonomyAttributeValueToken = gray.token,
            value = "Localized Gray",
        )

        val result = transactor.callReplicaReadOnly { session ->
            val values = fetcher.fetchProductTaxonomyAttributeValues(
                session = session,
                productTokens = listOf(product.token),
                localeKey = localeKey,
            )[product.token].orEmpty().map { it.attributeValues }
            val loadedAttribute = session.getByToken(DbTaxonomyAttribute::class, colorAttribute.token)!!
            val loadedValue = session.getByToken(DbTaxonomyAttributeValue::class, gray.token)!!
            assertThat(Hibernate.isInitialized(loadedAttribute.localizedData)).isFalse()
            assertThat(Hibernate.isInitialized(loadedValue.localizedData)).isFalse()
            values
        }

        with(result.single()) {
            assertThat(attribute!!.name).isEqualTo("Color")
            assertThat(values.single().value_).isEqualTo("Gray")
        }
    }

    @Test
    fun `falls back to the default name and value when the locale has no translation`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        )
        val red = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Color", value = "Red")
        createBrandTaggedValue(product.token, brand.token, colorAttribute.token, red.token)

        with(getProductTaxonomyAttributeValues(product.token, LocaleKey.GERMAN).single()) {
            assertThat(attribute!!.name).isEqualTo("Color")
            assertThat(values.single().value_).isEqualTo("Red")
        }
    }

    @Test
    fun `reads the Dynamo attribute name and value without loading the CRDB localized data`() {
        val color = createColorWithFrenchCrdbText()
        seedDynamoText(color, LocaleKey.FRENCH)

        val result = transactor.callReplicaReadOnly { session ->
            val values = fetcher.fetchProductTaxonomyAttributeValues(
                session = session,
                productTokens = listOf(color.productToken),
                localeKey = LocaleKey.FRENCH,
            )[color.productToken].orEmpty().map { it.attributeValues }
            val loadedAttribute = session.getByToken(DbTaxonomyAttribute::class, color.attributeToken)!!
            val loadedValue = session.getByToken(DbTaxonomyAttributeValue::class, color.valueToken)!!
            assertThat(Hibernate.isInitialized(loadedAttribute.localizedData)).isFalse()
            assertThat(Hibernate.isInitialized(loadedValue.localizedData)).isFalse()
            values
        }

        with(result.single()) {
            assertThat(attribute!!.name).isEqualTo(DYNAMO_NAME)
            assertThat(values.single().value_).isEqualTo(DYNAMO_VALUE)
        }
        assertNoLegacyAttributeReads()
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "  "])
    fun `falls back to the CRDB localized attribute name and value when the Dynamo text is blank`(text: String) {
        val color = createColorWithFrenchCrdbText()
        seedDynamoText(color, LocaleKey.FRENCH, name = text, value = text)

        with(getProductTaxonomyAttributeValues(color.productToken, LocaleKey.FRENCH).single()) {
            assertThat(attribute!!.name).isEqualTo(CRDB_NAME)
            assertThat(values.single().value_).isEqualTo(CRDB_VALUE)
        }
    }

    @Test
    fun `falls back to the CRDB localized attribute name and value when Dynamo has no translation`() {
        val color = createColorWithFrenchCrdbText()

        with(getProductTaxonomyAttributeValues(color.productToken, LocaleKey.FRENCH).single()) {
            assertThat(attribute!!.name).isEqualTo(CRDB_NAME)
            assertThat(values.single().value_).isEqualTo(CRDB_VALUE)
        }
        assertLegacyAttributeReadCount(2)
    }

    @Test
    fun `reads the CRDB localized attribute name and value when the attribute Dynamo read setting is off`() {
        val color = createColorWithFrenchCrdbText()
        seedDynamoText(color, LocaleKey.FRENCH)
        settingsMutator.writeSingleValue(
            LayoutServiceSetting.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_LAYOUT_261202,
            false,
        )

        with(getProductTaxonomyAttributeValues(color.productToken, LocaleKey.FRENCH).single()) {
            assertThat(attribute!!.name).isEqualTo(CRDB_NAME)
            assertThat(values.single().value_).isEqualTo(CRDB_VALUE)
        }
    }

    @Test
    fun `reads Dynamo for the opted-in attribute and CRDB for the opted-out one on the same product`() {
        settingsMutator.writeConfiguration(
            LayoutServiceSetting.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_LAYOUT_261202,
        ) {
            segments {
                testSegment(OPTED_IN_BUCKET) { directValue = true }
                default { directValue = false }
            }
        }
        val product = testSetupHelper.createProductForBrand(brandToken = testSetupHelper.createBrand().token)
        val color = createColorWithFrenchCrdbText(product = product)
        val material = createColorWithFrenchCrdbText(
            product = product,
            englishName = "Material",
            englishValue = "Cotton",
            crdbName = "Matière CRDB",
            crdbValue = "Coton CRDB",
        )
        seedDynamoText(color, LocaleKey.FRENCH)
        seedDynamoText(material, LocaleKey.FRENCH, name = "Matière Dynamo", value = "Coton Dynamo")
        settingsMutator.override(
            identifier = color.attributeToken,
            setting = LayoutServiceSetting.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_LAYOUT_261202,
            overrideBucketName = OPTED_IN_BUCKET,
        )

        val result = getProductTaxonomyAttributeValues(product.token, LocaleKey.FRENCH)

        assertThat(result.associate { it.attribute!!.name to it.values.single().value_ }).isEqualTo(
            mapOf(DYNAMO_NAME to DYNAMO_VALUE, "Matière CRDB" to "Coton CRDB"),
        )
    }

    @Test
    fun `reads the Dynamo translations of the attributes and their constrained values in one batch`() {
        val product = testSetupHelper.createProductForBrand(brandToken = testSetupHelper.createBrand().token)
        val color = createColorWithFrenchCrdbText(product = product)
        val material = createColorWithFrenchCrdbText(
            product = product,
            englishName = "Material",
            englishValue = "Cotton",
            crdbName = "Matière CRDB",
            crdbValue = "Coton CRDB",
        )
        seedDynamoText(color, LocaleKey.FRENCH)
        seedDynamoText(material, LocaleKey.FRENCH, name = "Matière Dynamo", value = "Coton Dynamo")
        localizationDataAccessor.reset()

        val result = getProductTaxonomyAttributeValues(product.token, LocaleKey.FRENCH)

        assertThat(result.associate { it.attribute!!.name to it.values.single().value_ }).isEqualTo(
            mapOf(DYNAMO_NAME to DYNAMO_VALUE, "Matière Dynamo" to "Coton Dynamo"),
        )
        assertThat(localizationDataAccessor.getTranslationMapsRequests).containsExactly(
            setOf(color.attributeToken.id, material.attributeToken.id),
        )
        assertThat(localizationDataAccessor.getTranslationMapRequests).isEmpty()
    }

    @Test
    fun `reads the entity attribute name and value for English even when Dynamo has a translation`() {
        val color = createColorWithFrenchCrdbText()
        seedDynamoText(color, LocaleKey.ENGLISH)

        with(getProductTaxonomyAttributeValues(color.productToken, LocaleKey.ENGLISH).single()) {
            assertThat(attribute!!.name).isEqualTo(ENGLISH_NAME)
            assertThat(values.single().value_).isEqualTo(ENGLISH_VALUE)
        }
    }

    @Test
    fun `returns nothing for a product with no attribute values`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        assertThat(getProductTaxonomyAttributeValues(product.token)).isEmpty()
    }

    @Test
    fun `batched lookup groups values per product and omits products without values`() {
        val brand = testSetupHelper.createBrand()
        val redProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val blueProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val untaggedProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        )
        val red = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Color", value = "Red")
        val blue = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Color", value = "Blue")
        createBrandTaggedValue(redProduct.token, brand.token, colorAttribute.token, red.token)
        createBrandTaggedValue(blueProduct.token, brand.token, colorAttribute.token, blue.token)

        val result = transactor.callReplicaReadOnly { session ->
            fetcher.fetchProductTaxonomyAttributeValues(
                session = session,
                productTokens = listOf(redProduct.token, blueProduct.token, untaggedProduct.token),
                localeKey = LocaleKey.ENGLISH,
            )
        }

        val valuesByProductToken = result.mapValues { (_, attributeValues) ->
            attributeValues.flatMap { attribute -> attribute.attributeValues.values.map { it.value_ } }
        }
        assertThat(valuesByProductToken).isEqualTo(
            mapOf(redProduct.token to listOf("Red"), blueProduct.token to listOf("Blue")),
        )
    }

    private fun createBrandTaggedValue(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>,
        taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>,
    ) {
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = productToken,
            brandToken = brandToken,
            taxonomyAttributeToken = taxonomyAttributeToken,
            taxonomyAttributeValueToken = taxonomyAttributeValueToken,
        )
    }

    private fun createColorWithFrenchCrdbText(
        product: ProductEvent = testSetupHelper.createProductForBrand(brandToken = testSetupHelper.createBrand().token),
        englishName: String = ENGLISH_NAME,
        englishValue: String = ENGLISH_VALUE,
        crdbName: String = CRDB_NAME,
        crdbValue: String = CRDB_VALUE,
    ): TaggedColor {
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(
            name = englishName,
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
        val red = testSetupHelper.createTaxonomyAttributeValue(
            attributeName = englishName,
            value = englishValue,
            valueLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
        createBrandTaggedValue(product.token, product.brandToken, colorAttribute.token, red.token)
        testSetupHelper.createTaxonomyAttributeLocalizedData(
            localeKey = LocaleKey.FRENCH,
            taxonomyAttributeToken = colorAttribute.token,
            name = crdbName,
        )
        testSetupHelper.createTaxonomyAttributeValueLocalizedData(
            localeKey = LocaleKey.FRENCH,
            taxonomyAttributeValueToken = red.token,
            value = crdbValue,
        )
        return TaggedColor(
            productToken = product.token,
            attributeToken = colorAttribute.token,
            valueToken = red.token,
            nameStringIdentifier = colorAttribute.nameLocalizableStringId!!,
            valueStringIdentifier = red.valueLocalizableStringId!!,
        )
    }

    private fun seedDynamoText(
        color: TaggedColor,
        locale: LocaleKey,
        name: String = DYNAMO_NAME,
        value: String = DYNAMO_VALUE,
    ) {
        taxonomyTranslationSeeder.seed(
            rootToken = color.attributeToken,
            field = LocalizableField.TAXONOMY_ATTRIBUTES__NAME,
            stringIdentifier = color.nameStringIdentifier,
            sourceText = ENGLISH_NAME,
            text = name,
            locale = locale,
        )
        taxonomyTranslationSeeder.seed(
            rootToken = color.attributeToken,
            field = LocalizableField.TAXONOMY_ATTRIBUTE_VALUES__VALUE,
            stringIdentifier = color.valueStringIdentifier,
            sourceText = ENGLISH_VALUE,
            text = value,
            locale = locale,
        )
    }

    private fun getProductTaxonomyAttributeValues(
        productToken: Token<PRODUCT>,
        localeKey: LocaleKey = LocaleKey.ENGLISH,
    ): List<ProductTaxonomyAttributeValues> = transactor.callReplicaReadOnly { session ->
        fetcher.fetchProductTaxonomyAttributeValues(session, listOf(productToken), localeKey)[productToken].orEmpty()
            .map { it.attributeValues }
    }

    private fun assertLegacyAttributeReadCount(count: Int) {
        assertThatMetric(TaxonomyLegacyLocalizedDataReadMetric)
            .withLabels(Labels.SITE withValue Site.ENTITY_LOCALIZED_DATA, Labels.ROOT withValue Root.TAXONOMY_ATTRIBUTE)
            .hasCountOf(count)
    }

    private fun assertNoLegacyAttributeReads() {
        assertThatMetric(TaxonomyLegacyLocalizedDataReadMetric)
            .withLabels(Labels.SITE withValue Site.ENTITY_LOCALIZED_DATA, Labels.ROOT withValue Root.TAXONOMY_ATTRIBUTE)
            .recordedNoMetrics()
    }

    private data class TaggedColor(
        val productToken: Token<PRODUCT>,
        val attributeToken: Token<TAXONOMY_ATTRIBUTE>,
        val valueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>,
        val nameStringIdentifier: LocalizableStringIdentifier,
        val valueStringIdentifier: LocalizableStringIdentifier,
    )
}
