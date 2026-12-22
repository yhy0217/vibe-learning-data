package com.faire.catalogs.products

import app.cash.backfila.embedded.Backfila
import com.faire.api.hasLocalizedMessageContaining
import com.faire.api.isBadRequest
import com.faire.api.isServiceException
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.localization.backfill.CatalogsFixStuckTranslationsBackfill
import com.faire.catalogs.products.ProductAssert.Companion.assertProduct
import com.faire.catalogs.taxonomy.createTaxonomyAttribute
import com.faire.catalogs.taxonomy.createTaxonomyAttributeValues
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.product.ProductBuilder
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.NUMERIC_ATTRIBUTE_VALUE_OUT_OF_RANGE
import com.faire.product.exceptions.ProductValidationException.Type.PERCENT_ATTRIBUTE_VALUE_OUT_OF_RANGE
import com.faire.products.taxonomy.createTaxonomyTypeAttributeValue
import com.faire.products.taxonomy.updateTaxonomyAttribute
import com.faire.proto.data.Product
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttribute.DataSource.DS
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.data.UserRole.TAXONOMY_EDITOR
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.DbTaxonomyAttribute
import com.faire.taxonomy.combine
import com.faire.taxonomy.toProductNumericAttributeValue
import com.faire.taxonomy.toProductStringAttributeValue
import com.faire.taxonomy.toProductTaxonomyAttributeMultipleValues
import com.faire.taxonomy.toProductTaxonomyAttributeValues
import com.faire.test.RunJobs
import com.faire.translator.client.backfill.AbstractFixStuckTranslationsBackfill
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductAttributeEditingTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioFactory: CatalogsProductAttributeEditingTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var backfila: Backfila

    private lateinit var adminUser: AdminUserTester
    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var product: Product
    private lateinit var taxonomyAttribute: TaxonomyAttribute
    private lateinit var percentageAttribute: TaxonomyAttribute
    private lateinit var integerAttribute: TaxonomyAttribute
    private lateinit var decimalAttribute: TaxonomyAttribute
    private lateinit var shortStringAttribute: TaxonomyAttribute
    private lateinit var longStringAttribute: TaxonomyAttribute
    private lateinit var taxonomyAttributeValue1: TaxonomyAttributeValue
    private lateinit var taxonomyAttributeValue2: TaxonomyAttributeValue
    private lateinit var attributeValues1: List<ProductTaxonomyAttributeValues>
    private lateinit var attributeValues2: List<ProductTaxonomyAttributeValues>
    private lateinit var allAttributeValues: List<ProductTaxonomyAttributeValues>

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        adminUser = testScenario.adminUser
        brand = testScenario.brand
        brandUser = testScenario.brandUser
        // explicitly reset the locale key for each test in case it was changed
        brandUser.setLocale(LocaleKey.ENGLISH)
        product = testScenario.product
        taxonomyAttribute = testScenario.taxonomyAttribute
        percentageAttribute = testScenario.percentageAttribute
        integerAttribute = testScenario.integerAttribute
        decimalAttribute = testScenario.decimalAttribute
        shortStringAttribute = testScenario.shortStringAttribute
        longStringAttribute = testScenario.longStringAttribute
        taxonomyAttributeValue1 = testScenario.taxonomyAttributeValue1
        taxonomyAttributeValue2 = testScenario.taxonomyAttributeValue2

        val allAttributes = listOf(
            taxonomyAttribute,
            percentageAttribute,
            integerAttribute,
            decimalAttribute,
            shortStringAttribute,
            longStringAttribute,
        )

        for (attribute in allAttributes) {
            serviceEventFixture.createTaxonomyTypeAttributeValue(
                version = 1L,
                taxonomyTypeToken = product.taxonomyType!!.token!!.toToken(),
                taxonomyAttributeToken = attribute.token!!.toToken(),
                deleted = false,
            )
        }

        attributeValues1 = listOf(
            (taxonomyAttribute to taxonomyAttributeValue1).toProductTaxonomyAttributeValues(),
        )

        attributeValues2 = listOf(
            (taxonomyAttribute to taxonomyAttributeValue2).toProductTaxonomyAttributeValues(),
        )
        allAttributeValues = listOf(
            attributeValues1.single(),
            attributeValues2.single(),
            percentageAttribute.toProductNumericAttributeValue(3_02L),
        ).combine()
        settingsMutator.writeSingleValue(LocalizationSetting.ENABLE_LOCALIZATION_BACKFILL, true)
    }

    @Test
    @RunJobs
    fun `create product with attributes and update attributes`() {
        val newProduct = brandUser.createProduct(
            product.copy(
                token = null,
                attributeValues = allAttributeValues,
            ),
        ).product!!

        assertThat(newProduct.token).isNotEqualTo(product.token)
        assertProduct(newProduct).hasProductTaxonomyAttributeValues(allAttributeValues)

        assertProduct(adminUser.getProductByToken(newProduct.token!!))
            .hasProductTaxonomyAttributeValues(allAttributeValues)
        assertProduct(brandUser.getProduct(newProduct.token!!)).hasProductTaxonomyAttributeValues(allAttributeValues)

        brandUser.updateProduct(
            newProduct.copy(attributeValues = attributeValues2),
        )

        assertThat(adminUser.getProductByToken(newProduct.token!!).attributeValues)
            .isEqualTo(attributeValues2)
        assertThat(brandUser.getProduct(newProduct.token!!).attributeValues)
            .isEqualTo(attributeValues2)

        // Translate all the taxonomy stuff
        clock.advance(AbstractFixStuckTranslationsBackfill.DEFAULT_MINIMUM_TIME_STUCK.toMillis())
        backfila.runBackfill<CatalogsFixStuckTranslationsBackfill>()

        brandUser.setLocale(LocaleKey.FRENCH)
        assertThat(brandUser.getProduct(newProduct.token!!).attributeValues)
            .isEqualTo(
                attributeValues2.map { attributeValue ->
                    attributeValue.copy(
                        attribute = attributeValue.attribute?.copy(
                            name = "fr:${attributeValue.attribute!!.name}",
                        ),
                        values = attributeValue.values.map { value -> value.copy(value_ = "fr:${value.value_}") },
                    )
                },
            )
    }

    @Test
    @RunJobs
    fun `add attributes to existing product`() {
        assertThat(brandUser.getProduct(product.token!!).attributeValues).isEmpty()

        val product = brandUser.updateProduct(
            product.copy(attributeValues = allAttributeValues),
        ).product!!

        assertProduct(product).hasProductTaxonomyAttributeValues(allAttributeValues)

        assertProduct(adminUser.getProductByToken(product.token!!)).hasProductTaxonomyAttributeValues(allAttributeValues)
        assertProduct(brandUser.getProduct(product.token!!)).hasProductTaxonomyAttributeValues(allAttributeValues)
    }

    @Test
    fun `remove attributes from product`() {
        val product = brandUser.updateProduct(
            product.copy(attributeValues = allAttributeValues),
        ).product!!

        assertProduct(product).hasProductTaxonomyAttributeValues(allAttributeValues)

        val updatedProduct = brandUser.updateProduct(
            product.copy(attributeValues = listOf()),
        ).product!!

        assertThat(updatedProduct.attributeValues).isEmpty()
        assertThat(adminUser.getProductByToken(product.token!!).attributeValues).isEmpty()
        assertThat(brandUser.getProduct(product.token!!).attributeValues).isEmpty()
    }

    @Test
    fun `add DS sourced attribute fails`() {
        val (attribute, values) = adminUser.createTaxonomyAttributeValues(
            attributeName = "Flavour",
            dataSource = DS,
            attributeValues = listOf("Sour", "Sweet"),
        )

        serviceEventFixture.createTaxonomyTypeAttributeValue(
            version = 1L,
            taxonomyTypeToken = product.taxonomyType!!.token!!.toToken(),
            taxonomyAttributeToken = attribute.token!!.toToken(),
            deleted = false,
        )

        assertThatThrownBy {
            brandUser.updateProduct(
                product.copy(
                    attributeValues = listOf((attribute to values).toProductTaxonomyAttributeMultipleValues()),
                ),
            )
        }.isBadRequest("Attribute ${attribute.name} cannot be linked to products with source BRAND_TAG.")

        // Can link product to BRAND and ALL data sourced attributes though
        for ((brandSource, value) in DbTaxonomyAttribute.BRAND_SOURCED_DATA_SOURCES.zip(values)) {
            serviceEventFixture.updateTaxonomyAttribute(attribute.token!!.toToken()) { event ->
                event.copy(dataSource = brandSource)
            }

            brandUser.updateProduct(
                product.copy(
                    attributeValues = listOf((attribute to value).toProductTaxonomyAttributeValues()),
                ),
            )
        }
    }

    @Test
    fun `add multiple of the same attribute value to a product`() {
        var updatedProduct = brandUser.updateProduct(
            product.copy(attributeValues = listOf(attributeValues1.single(), attributeValues1.single())),
        ).product!!
        assertThat(updatedProduct.attributeValues).isEqualTo(attributeValues1)

        updatedProduct = brandUser.updateProduct(
            updatedProduct.copy(
                attributeValues = listOf(
                    attributeValues1.single(),
                    attributeValues2.single(),
                    attributeValues2.single(),
                ).combine(),
            ),
        ).product!!
        assertProduct(updatedProduct).hasProductTaxonomyAttributeValues(
            listOf(attributeValues1.single(), attributeValues2.single()).combine(),
        )
    }

    @Test
    fun `add attribute to product after removing`() {
        val product = brandUser.updateProduct(product.copy(attributeValues = allAttributeValues)).product!!
        assertProduct(product).hasProductTaxonomyAttributeValues(allAttributeValues)

        var updatedProduct = brandUser.updateProduct(product.copy(attributeValues = listOf())).product!!
        assertThat(updatedProduct.attributeValues).isEmpty()

        updatedProduct = brandUser.updateProduct(product.copy(attributeValues = allAttributeValues)).product!!
        assertProduct(updatedProduct).hasProductTaxonomyAttributeValues(allAttributeValues)
    }

    @Test
    fun `add too many values to select attribute`() {
        val attributeAndValues = adminUser.createTaxonomyAttributeValues(
            attributeName = "Season",
            attributeValues = listOf("Fall", "Winter", "Summer", "Spring"),
            attributeType = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            maxNumberOfValues = 2L,
        )

        serviceEventFixture.createTaxonomyTypeAttributeValue(
            version = 1L,
            taxonomyTypeToken = product.taxonomyType!!.token!!.toToken(),
            taxonomyAttributeToken = attributeAndValues.first.token!!.toToken(),
            deleted = false,
        )

        assertThatThrownBy {
            brandUser.updateProduct(
                product.copy(attributeValues = listOf(attributeAndValues.toProductTaxonomyAttributeMultipleValues())),
            )
        }.isBadRequest("Attribute Season can only have 2 value(s) set")

        val product2 = brandUser.updateProduct(
            product.copy(
                attributeValues = listOf(
                    (attributeAndValues.first to attributeAndValues.second.take(1))
                        .toProductTaxonomyAttributeMultipleValues(),
                ),
            ),
        ).product!!

        assertThat(product2.attributeValues.single { it.attribute!!.name == "Season" }.values.mapNotNull { it.value_ })
            .containsExactlyInAnyOrder("Fall")

        val product3 = brandUser.updateProduct(
            product.copy(
                attributeValues = listOf(
                    (attributeAndValues.first to attributeAndValues.second.take(2))
                        .toProductTaxonomyAttributeMultipleValues(),
                ),
            ),
        ).product!!

        assertThat(product3.attributeValues.single { it.attribute!!.name == "Season" }.values.mapNotNull { it.value_ })
            .containsExactlyInAnyOrder("Fall", "Winter")
    }

    @Test
    fun `percentage attribute values are validated`() {
        assertThatThrownBy {
            brandUser.updateProduct(
                product.copy(attributeValues = listOf(percentageAttribute.toProductNumericAttributeValue(-1L))),
            )
        }
            .isServiceException(PERCENT_ATTRIBUTE_VALUE_OUT_OF_RANGE)
            .hasLocalizedMessageContaining("Percentage attribute values must be between 0.00 and 100.00")

        assertThatThrownBy {
            brandUser.updateProduct(
                product.copy(attributeValues = listOf(percentageAttribute.toProductNumericAttributeValue(100_01L))),
            )
        }
            .isServiceException(PERCENT_ATTRIBUTE_VALUE_OUT_OF_RANGE)
            .hasLocalizedMessageContaining("Percentage attribute values must be between 0.00 and 100.00")

        val zeroBpsAttributeValue = percentageAttribute.toProductNumericAttributeValue(0L)
        assertThat(brandUser.updateProduct(product.copy(attributeValues = listOf(zeroBpsAttributeValue))))
            .extracting { it.product?.attributeValues?.singleOrNull() }
            .isEqualTo(zeroBpsAttributeValue)

        val oneHundredPctBpsAttributeValue = percentageAttribute.toProductNumericAttributeValue(100_00L)
        assertThat(brandUser.updateProduct(product.copy(attributeValues = listOf(oneHundredPctBpsAttributeValue))))
            .extracting { it.product?.attributeValues?.singleOrNull() }
            .isEqualTo(oneHundredPctBpsAttributeValue)
    }

    @Test
    fun `integer attribute values should be validated`() {
        assertThatThrownBy {
            brandUser.updateProduct(
                product.copy(attributeValues = listOf(integerAttribute.toProductNumericAttributeValue(-501L))),
            )
        }
            .isServiceException(NUMERIC_ATTRIBUTE_VALUE_OUT_OF_RANGE)
            .hasLocalizedMessageContaining("Numeric attribute values must be between -500 and 500")

        assertThatThrownBy {
            brandUser.updateProduct(
                product.copy(attributeValues = listOf(integerAttribute.toProductNumericAttributeValue(501L))),
            )
        }
            .isServiceException(NUMERIC_ATTRIBUTE_VALUE_OUT_OF_RANGE)
            .hasLocalizedMessageContaining("Numeric attribute values must be between -500 and 500")

        val fiveHundredAttributeValue = integerAttribute.toProductNumericAttributeValue(500L)
        assertThat(brandUser.updateProduct(product.copy(attributeValues = listOf(fiveHundredAttributeValue))))
            .extracting { it.product?.attributeValues?.singleOrNull() }
            .isEqualTo(fiveHundredAttributeValue)

        val negativeFiveHundredAttributeValue = integerAttribute.toProductNumericAttributeValue(-500L)
        assertThat(brandUser.updateProduct(product.copy(attributeValues = listOf(negativeFiveHundredAttributeValue))))
            .extracting { it.product?.attributeValues?.singleOrNull() }
            .isEqualTo(negativeFiveHundredAttributeValue)
    }

    @Test
    fun `decimal attribute values should be validated`() {
        assertThatThrownBy {
            brandUser.updateProduct(
                product.copy(attributeValues = listOf(decimalAttribute.toProductNumericAttributeValue(-1_01L))),
            )
        }
            .isServiceException(NUMERIC_ATTRIBUTE_VALUE_OUT_OF_RANGE)
            .hasLocalizedMessageContaining("Numeric attribute values must be between 0 and 20,000")

        assertThatThrownBy {
            brandUser.updateProduct(
                product.copy(attributeValues = listOf(decimalAttribute.toProductNumericAttributeValue(200_123456))),
            )
        }
            .isServiceException(NUMERIC_ATTRIBUTE_VALUE_OUT_OF_RANGE)
            .hasLocalizedMessageContaining("Numeric attribute values must be between 0 and 20,000")

        val twoHundredAttributeValue = decimalAttribute.toProductNumericAttributeValue(200_00L)
        assertThat(brandUser.updateProduct(product.copy(attributeValues = listOf(twoHundredAttributeValue))))
            .extracting { it.product?.attributeValues?.singleOrNull() }
            .isEqualTo(twoHundredAttributeValue)

        val zeroAttributeValue = decimalAttribute.toProductNumericAttributeValue(0L)
        assertThat(brandUser.updateProduct(product.copy(attributeValues = listOf(zeroAttributeValue))))
            .extracting { it.product?.attributeValues?.singleOrNull() }
            .isEqualTo(zeroAttributeValue)
    }

    @Test
    fun `short string attribute values should be validated`() {
        assertThatThrownBy {
            brandUser.updateProduct(
                product.copy(
                    attributeValues = listOf(
                        shortStringAttribute.toProductStringAttributeValue("a".repeat(201)),
                    ),
                ),
            )
        }
            .isServiceException(ProductValidationException.Type.STRING_ATTRIBUTE_VALUE_TOO_LONG)
            .hasLocalizedMessageContaining("String attribute values must have length within 200 characters")

        val twoHundredCharacterAttributeValue = shortStringAttribute.toProductStringAttributeValue("a".repeat(200))
        assertThat(brandUser.updateProduct(product.copy(attributeValues = listOf(twoHundredCharacterAttributeValue))))
            .extracting { it.product?.attributeValues?.singleOrNull() }
            .isEqualTo(twoHundredCharacterAttributeValue)

        val oneCharacterAttributeValue = shortStringAttribute.toProductStringAttributeValue("a")
        assertThat(brandUser.updateProduct(product.copy(attributeValues = listOf(oneCharacterAttributeValue))))
            .extracting { it.product?.attributeValues?.singleOrNull() }
            .isEqualTo(oneCharacterAttributeValue)
    }

    @Test
    fun `long string attribute values should be validated`() {
        assertThatThrownBy {
            brandUser.updateProduct(
                product.copy(
                    attributeValues = listOf(
                        longStringAttribute.toProductStringAttributeValue("a".repeat(2001)),
                    ),
                ),
            )
        }
            .isServiceException(ProductValidationException.Type.STRING_ATTRIBUTE_VALUE_TOO_LONG)
            .hasLocalizedMessageContaining("String attribute values must have length within 2,000 characters")

        val twoHundredCharacterAttributeValue = longStringAttribute.toProductStringAttributeValue("a".repeat(2000))
        assertThat(brandUser.updateProduct(product.copy(attributeValues = listOf(twoHundredCharacterAttributeValue))))
            .extracting { it.product?.attributeValues?.singleOrNull() }
            .isEqualTo(twoHundredCharacterAttributeValue)

        val oneCharacterAttributeValue = longStringAttribute.toProductStringAttributeValue("a")
        assertThat(brandUser.updateProduct(product.copy(attributeValues = listOf(oneCharacterAttributeValue))))
            .extracting { it.product?.attributeValues?.singleOrNull() }
            .isEqualTo(oneCharacterAttributeValue)
    }

    @Test
    @RunJobs
    fun `can add multiple of different types of attributes to product`() {
        val otherAttributeAndValues1 = adminUser.createTaxonomyAttributeValues(
            attributeName = "Season",
            attributeValues = listOf("Fall", "Winter"),
        )
        val otherAttributeAndValues2 = adminUser.createTaxonomyAttributeValues(
            attributeName = "Flavor",
            attributeValues = listOf("Cranberry"),
            attributeType = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            maxNumberOfValues = 1L,
        )

        val percentageAttribute2 = adminUser.createTaxonomyAttribute(
            name = "Opacity",
            type = TaxonomyAttributeType.PERCENTAGE,
            displayOnProductPage = true,
            displayAsPill = false,
            isFilterable = false,
        ).attribute!!

        val decimalAttribute2 = adminUser.createTaxonomyAttribute(
            name = "Decimal",
            type = TaxonomyAttributeType.DECIMAL,
            displayOnProductPage = true,
            displayAsPill = false,
            isFilterable = false,
            valueUpperLimit = 50_00L,
            valueLowerLimit = -50_00L,
            numberOfFractionalDigits = 2,
        ).attribute!!

        val integerAttribute2 = adminUser.createTaxonomyAttribute(
            name = "Integer",
            type = TaxonomyAttributeType.INTEGER,
            displayOnProductPage = true,
            displayAsPill = false,
            isFilterable = false,
            valueUpperLimit = 1000L,
            valueLowerLimit = 0L,
        ).attribute!!

        val shortStringAttribute2 = adminUser.createTaxonomyAttribute(
            name = "Short String",
            type = TaxonomyAttributeType.TEXT,
            displayOnProductPage = true,
            displayAsPill = false,
            isFilterable = false,
            valueUpperLimit = 50L,
        ).attribute!!

        val longStringAttribute2 = adminUser.createTaxonomyAttribute(
            name = "Long String",
            type = TaxonomyAttributeType.TEXT,
            displayOnProductPage = true,
            displayAsPill = false,
            isFilterable = false,
            valueUpperLimit = 1000L,
        ).attribute!!

        val allNewAttributes = listOf(
            otherAttributeAndValues1.first,
            otherAttributeAndValues2.first,
            percentageAttribute2,
            decimalAttribute2,
            integerAttribute2,
            shortStringAttribute2,
            longStringAttribute2,
        )

        for (attribute in allNewAttributes) {
            serviceEventFixture.createTaxonomyTypeAttributeValue(
                version = 1L,
                taxonomyTypeToken = product.taxonomyType!!.token!!.toToken(),
                taxonomyAttributeToken = attribute.token!!.toToken(),
                deleted = false,
            )
        }

        val allAttributeValues = allAttributeValues + listOf(
            percentageAttribute2.toProductNumericAttributeValue(30_00L),
            otherAttributeAndValues1.toProductTaxonomyAttributeMultipleValues(),
            otherAttributeAndValues2.toProductTaxonomyAttributeMultipleValues(),
            decimalAttribute2.toProductNumericAttributeValue(20_00L),
            integerAttribute2.toProductNumericAttributeValue(999L),
            shortStringAttribute2.toProductStringAttributeValue("Flour, eggs, and sugar"),
            longStringAttribute2.toProductStringAttributeValue(
                "fresh fruits and vegetables, whole grains (such as oats, brown rice and barley), " +
                    "nuts, beans, fish, shellfish and eggs",
            ),
        )

        val updatedProduct = brandUser.updateProduct(product.copy(attributeValues = allAttributeValues)).product!!
        assertProduct(updatedProduct).hasProductTaxonomyAttributeValues(allAttributeValues)
    }

    private class CatalogsProductAttributeEditingTestScenario(
        val adminUser: AdminUserTester,
        val brand: BrandEvent,
        val brandUser: BrandUserTester,
        val product: Product,
        val taxonomyAttribute: TaxonomyAttribute,
        val percentageAttribute: TaxonomyAttribute,
        val integerAttribute: TaxonomyAttribute,
        val decimalAttribute: TaxonomyAttribute,
        val shortStringAttribute: TaxonomyAttribute,
        val longStringAttribute: TaxonomyAttribute,
        val taxonomyAttributeValue1: TaxonomyAttributeValue,
        val taxonomyAttributeValue2: TaxonomyAttributeValue,
    ) : TestScenario {
        @Singleton
        class Factory @Inject internal constructor(
            private val adminUserTesterFactory: AdminUserTester.Factory,
            private val brandUserTesterFactory: BrandUserTester.Factory,
            private val brandBuilderProvider: Provider<BrandBuilder>,
            private val productBuilderProvider: Provider<ProductBuilder>,
        ) : TestScenarioFactory<CatalogsProductAttributeEditingTestScenario>() {
            override fun create(): CatalogsProductAttributeEditingTestScenario {
                val brand = brandBuilderProvider.get().build()
                val brandUser = brandUserTesterFactory.signUp(brand)
                val product = productBuilderProvider.get().build(brand)

                val adminUser = adminUserTesterFactory.create(additionalRoles = listOf(TAXONOMY_EDITOR))

                val (attribute, values) = adminUser.createTaxonomyAttributeValues(
                    "Fit",
                    listOf("Petite", "Regular"),
                )

                val percentageAttribute = adminUser.createTaxonomyAttribute(
                    name = "Alcohol By Volume",
                    type = TaxonomyAttributeType.PERCENTAGE,
                    displayOnProductPage = true,
                    displayAsPill = false,
                    isFilterable = false,
                ).attribute!!

                val integerAttribute = adminUser.createTaxonomyAttribute(
                    name = "Length",
                    type = TaxonomyAttributeType.INTEGER,
                    displayAsPill = false,
                    displayOnProductPage = true,
                    isFilterable = false,
                    valueUpperLimit = 500L,
                    valueLowerLimit = -500L,
                ).attribute!!

                val decimalAttribute = adminUser.createTaxonomyAttribute(
                    name = "Decimal Attribute",
                    type = TaxonomyAttributeType.DECIMAL,
                    displayOnProductPage = false,
                    displayAsPill = false,
                    isFilterable = false,
                    valueLowerLimit = 0L,
                    valueUpperLimit = 200_00L,
                    numberOfFractionalDigits = 5,
                ).attribute!!

                val shortStringAttribute = adminUser.createTaxonomyAttribute(
                    name = "Fabric Content",
                    type = TaxonomyAttributeType.TEXT,
                    displayOnProductPage = true,
                    isFilterable = false,
                    displayAsPill = false,
                    valueUpperLimit = 200L,
                ).attribute!!

                val longStringAttribute = adminUser.createTaxonomyAttribute(
                    name = "Ingredients",
                    type = TaxonomyAttributeType.TEXT,
                    displayOnProductPage = true,
                    isFilterable = false,
                    displayAsPill = false,
                    valueUpperLimit = 2000L,
                ).attribute!!

                return CatalogsProductAttributeEditingTestScenario(
                    adminUser = adminUser,
                    brand = brand,
                    brandUser = brandUser,
                    product = product,
                    taxonomyAttribute = attribute,
                    percentageAttribute = percentageAttribute,
                    taxonomyAttributeValue1 = values[0],
                    taxonomyAttributeValue2 = values[1],
                    integerAttribute = integerAttribute,
                    decimalAttribute = decimalAttribute,
                    shortStringAttribute = shortStringAttribute,
                    longStringAttribute = longStringAttribute,
                )
            }
        }
    }
}
