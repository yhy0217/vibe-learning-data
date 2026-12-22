package com.faire.catalogs.taxonomy

import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.getProductsVariationAttributes
import com.faire.catalogs.products.updateProductVariationAttributes
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test_scenario.CatalogsProductWithAttributesTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductVariationMapTaxonomyAttributes
import com.faire.proto.data.ProductVariationValueTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.scenario.TestScenarioRunner
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductVariantAttributeEditorValidationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsProductWithAttributesTestScenario.Factory

    private lateinit var scentAttribute: TaxonomyAttribute
    private lateinit var fruityAttributeValue: TaxonomyAttributeValue
    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var adminUser: AdminUserTester
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var product: Product
    private lateinit var attribute: TaxonomyAttribute
    private lateinit var attributeValues: List<TaxonomyAttributeValue>
    private lateinit var redAttributeValue: TaxonomyAttributeValue
    private lateinit var greenAttributeValue: TaxonomyAttributeValue
    private lateinit var blueAttributeValue: TaxonomyAttributeValue

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUser
        adminUser = testScenario.adminUser
        productToken = testScenario.productToken
        product = testScenario.product
        scentAttribute = testScenario.scentAttribute
        fruityAttributeValue = testScenario.fruityAttributeValue
        attribute = testScenario.attribute
        attributeValues = testScenario.attributeValues
        redAttributeValue = testScenario.redAttributeValue
        greenAttributeValue = testScenario.greenAttributeValue
        blueAttributeValue = testScenario.blueAttributeValue
    }

    @Test
    fun `brand specifies too many variations`() {
        productBuilderProvider.get().build(brand)

        assertThatThrownBy {
            brandUser.updateProductVariationAttributes(
                productToken = productToken,
                variationAttributes = listOf(
                    ProductVariationMapTaxonomyAttributes(),
                    ProductVariationMapTaxonomyAttributes(),
                    ProductVariationMapTaxonomyAttributes(),
                    ProductVariationMapTaxonomyAttributes(),
                ),
            )
        }.isBadRequest().hasMessageContaining("A product can have at most 3 variation map entries")
    }

    @Test
    fun `missing variation name`() {
        productBuilderProvider.get().build(brand)

        assertThatThrownBy {
            brandUser.updateProductVariationAttributes(
                productToken = productToken,
                variationAttributes = listOf(
                    ProductVariationMapTaxonomyAttributes(),
                ),
            )
        }.isBadRequest().hasMessageContaining("Variation name must be set")
    }

    @Test
    fun `missing attribute token`() {
        productBuilderProvider.get().build(brand)

        assertThatThrownBy {
            brandUser.updateProductVariationAttributes(
                productToken = productToken,
                variationAttributes = listOf(
                    ProductVariationMapTaxonomyAttributes(
                        productVariationName = "colour",
                    ),
                ),
            )
        }.isBadRequest().hasMessageContaining("Taxonomy attribute token must be set for colour")
    }

    @Test
    fun `missing variation value`() {
        productBuilderProvider.get().build(brand)

        assertThatThrownBy {
            brandUser.updateProductVariationAttributes(
                productToken = productToken,
                variationAttributes = listOf(
                    ProductVariationMapTaxonomyAttributes(
                        productVariationName = "colour",
                        taxonomyAttribute = ProductTaxonomyAttribute(
                            token = attribute.token,
                        ),
                        variationValuesAndAttributeValues = listOf(
                            ProductVariationValueTaxonomyAttributeValues(),
                        ),
                    ),
                ),
            )
        }.isBadRequest().hasMessageContaining("Variation value missing for value in colour")
    }

    @Test
    fun `missing attribute value token for variation value`() {
        productBuilderProvider.get().build(brand)

        assertThatThrownBy {
            brandUser.updateProductVariationAttributes(
                productToken = productToken,
                variationAttributes = listOf(
                    ProductVariationMapTaxonomyAttributes(
                        productVariationName = "colour",
                        taxonomyAttribute = ProductTaxonomyAttribute(
                            token = attribute.token,
                        ),
                        variationValuesAndAttributeValues = listOf(
                            ProductVariationValueTaxonomyAttributeValues(
                                productVariationValue = "Red",
                                taxonomyAttributeValues = listOf(
                                    ProductTaxonomyAttributeValue(
                                        token = null,
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
            )
        }.isBadRequest().hasMessageContaining("Attribute value token missing for colour:Red")
    }

    @Test
    fun `attribute value token doesn't belong to attribute`() {
        productBuilderProvider.get().build(brand)

        brandUser.updateProductVariationAttributes(
            productToken = productToken,
            variationAttributes = listOf(
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "colour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = attribute.token,
                    ),
                    variationValuesAndAttributeValues = listOf(
                        ProductVariationValueTaxonomyAttributeValues(
                            productVariationValue = "Red",
                            taxonomyAttributeValues = listOf(
                                ProductTaxonomyAttributeValue(
                                    token = fruityAttributeValue.token,
                                ),
                                ProductTaxonomyAttributeValue(
                                    token = redAttributeValue.token!!,
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )

        assertThat(TestErrorAppender.takeLastMessage())
            .contains("Attribute value ${fruityAttributeValue.token} is not a valid value for attribute ${attribute.token}")

        val storedTaxonomyValue = brandUser.getProductsVariationAttributes(productToken).productResults.single()
            .variationAttributes.single()
            .variationValuesAndAttributeValues.single()
            .taxonomyAttributeValues.single()

        assertThat(storedTaxonomyValue.token).isEqualTo(redAttributeValue.token)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `attribute token is not valid`() {
        productBuilderProvider.get().build(brand)

        brandUser.updateProductVariationAttributes(
            productToken = productToken,
            variationAttributes = listOf(
                // Invalid attribute
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "scent",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = "ta_invalid",
                    ),
                    variationValuesAndAttributeValues = listOf(
                        ProductVariationValueTaxonomyAttributeValues(
                            productVariationValue = "Fruity",
                            taxonomyAttributeValues = listOf(
                                ProductTaxonomyAttributeValue(
                                    token = fruityAttributeValue.token,
                                ),
                            ),
                        ),
                    ),
                ),
                // Valid attribute
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "colour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = attribute.token,
                    ),
                    variationValuesAndAttributeValues = listOf(
                        ProductVariationValueTaxonomyAttributeValues(
                            productVariationValue = "Red",
                            taxonomyAttributeValues = listOf(
                                ProductTaxonomyAttributeValue(
                                    token = redAttributeValue.token!!,
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )

        assertThat(TestWarningAppender.takeLastMessageContaining("ta_invalid"))
            .contains(
                "Attribute token ta_invalid is not a valid attribute." +
                    "Map of variation scent to this attribute will not be saved.",
            )

        val storedTaxonomyValue = brandUser.getProductsVariationAttributes(productToken).productResults.single()
            .variationAttributes.single()
            .variationValuesAndAttributeValues.single()
            .taxonomyAttributeValues.single()

        assertThat(storedTaxonomyValue.token).isEqualTo(redAttributeValue.token)
    }
}
