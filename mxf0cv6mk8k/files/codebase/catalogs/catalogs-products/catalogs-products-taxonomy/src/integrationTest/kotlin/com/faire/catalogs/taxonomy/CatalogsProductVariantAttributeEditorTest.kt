package com.faire.catalogs.taxonomy

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductVariationMapEntryAttribute
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductVariationMapEntryAttributeTable
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductVariationMapEntryValueAttributeValue
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogProductVariationMapEntryValueAttributeValueTable
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.products.getProductsVariationAttributes
import com.faire.catalogs.products.service.ProductVariationAttributeEditor
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.products.updateProductVariationAttributes
import com.faire.catalogs.taxonomy.queries.CatalogsTaxonomyQueries
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test_scenario.CatalogsProductWithAttributesTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.ProductVariationMapTaxonomyAttributes
import com.faire.proto.data.ProductVariationValueTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import javax.persistence.OptimisticLockException

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsProductVariantAttributeEditorTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productVariationAttributeEditor: ProductVariationAttributeEditor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsProductWithAttributesTestScenario.Factory

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var adminUser: AdminUserTester
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var product: Product

    private lateinit var scentAttribute: TaxonomyAttribute
    private lateinit var fruityAttributeValue: TaxonomyAttributeValue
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
    fun `set and update attribute values for product`() {
        var variantAttributes = brandUser.updateProductVariationAttributes(
            productToken = productToken,
            variationAttributes = listOf(
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "colour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = attribute.token,
                    ),
                    variationValuesAndAttributeValues = listOf(
                        ProductVariationValueTaxonomyAttributeValues(
                            productVariationValue = "red",
                            taxonomyAttributeValues = listOf(
                                ProductTaxonomyAttributeValue(
                                    token = redAttributeValue.token!!,
                                ),
                                ProductTaxonomyAttributeValue(
                                    token = greenAttributeValue.token!!,
                                ),
                            ),
                        ),
                    ),
                ),
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "colour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = attribute.token,
                    ),
                    variationValuesAndAttributeValues = listOf(
                        ProductVariationValueTaxonomyAttributeValues(
                            productVariationValue = "blue",
                            taxonomyAttributeValues = listOf(
                                ProductTaxonomyAttributeValue(
                                    token = blueAttributeValue.token!!,
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        ).variationAttributes

        transactor.callPrimary { session ->
            val dbEntities = listAllVariantAttributeValues(session)
            assertThat(dbEntities).allMatch { !it.deleted }
            assertThat(dbEntities).hasSize(3)

            with(dbEntities.filter { it.productVariationName == "colour" && it.productVariationValue == "red" }) {
                assertThat(this).hasSize(2)
                assertThat(this.map { it.taxonomyAttributeValue.value }).containsExactlyInAnyOrder(
                    "Red",
                    "Green",
                )
            }
            with(dbEntities.filter { it.productVariationName == "colour" && it.productVariationValue == "blue" }) {
                assertThat(this).hasSize(1)
                assertThat(this.map { it.taxonomyAttributeValue.value }).containsExactlyInAnyOrder(
                    "Blue",
                )
            }
        }

        assertThat(variantAttributes)
            .hasSize(1)
            .allMatch { it.productVariationName == "colour" && it.taxonomyAttribute?.token == attribute.token }

        with(variantAttributes.flatMap { it.variationValuesAndAttributeValues }) {
            assertThat(this).hasSize(2)
            assertThat(this.map { it.productVariationValue to it.taxonomyAttributeValues.map { it.token } })
                .usingRecursiveComparison()
                .ignoringCollectionOrder()
                .isEqualTo(
                    listOf(
                        "red" to listOf(redAttributeValue.token!!, greenAttributeValue.token!!),
                        "blue" to listOf(blueAttributeValue.token!!),
                    ),
                )
        }

        variantAttributes = brandUser.updateProductVariationAttributes(
            productToken = productToken,
            variationAttributes = listOf(
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "colour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = attribute.token,
                    ),
                    variationValuesAndAttributeValues = listOf(
                        ProductVariationValueTaxonomyAttributeValues(
                            productVariationValue = "red",
                            taxonomyAttributeValues = listOf(
                                ProductTaxonomyAttributeValue(
                                    token = greenAttributeValue.token!!,
                                ),
                                ProductTaxonomyAttributeValue(
                                    token = blueAttributeValue.token!!,
                                ),
                            ),
                        ),
                    ),
                ),
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "colour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = attribute.token,
                    ),
                    variationValuesAndAttributeValues = listOf(
                        ProductVariationValueTaxonomyAttributeValues(
                            productVariationValue = "blue",
                            taxonomyAttributeValues = listOf(
                                ProductTaxonomyAttributeValue(
                                    token = redAttributeValue.token!!,
                                ),
                                ProductTaxonomyAttributeValue(
                                    token = greenAttributeValue.token!!,
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        ).variationAttributes

        transactor.callPrimary { session ->
            val dbEntities = listAllVariantAttributeValues(session, includeDeleted = false)
            assertThat(dbEntities).hasSize(4)

            with(dbEntities.filter { it.productVariationName == "colour" && it.productVariationValue == "red" }) {
                assertThat(this).hasSize(2)
                assertThat(this.map { it.taxonomyAttributeValue.value }).containsExactlyInAnyOrder(
                    "Blue",
                    "Green",
                )
            }
            with(dbEntities.filter { it.productVariationName == "colour" && it.productVariationValue == "blue" }) {
                assertThat(this).hasSize(2)
                assertThat(this.map { it.taxonomyAttributeValue.value }).containsExactlyInAnyOrder(
                    "Red",
                    "Green",
                )
            }
        }

        assertThat(variantAttributes)
            .hasSize(1)
            .allMatch { it.productVariationName == "colour" && it.taxonomyAttribute?.token == attribute.token }

        with(variantAttributes.flatMap { it.variationValuesAndAttributeValues }) {
            assertThat(this).hasSize(2)
            assertThat(this.map { it.productVariationValue to it.taxonomyAttributeValues.map { it.token } })
                .usingRecursiveComparison()
                .ignoringCollectionOrder()
                .isEqualTo(
                    listOf(
                        "red" to listOf(blueAttributeValue.token!!, greenAttributeValue.token!!),
                        "blue" to listOf(redAttributeValue.token!!, greenAttributeValue.token!!),
                    ),
                )
        }
    }

    @Test
    fun `get variant attributes`() {
        val variantAttributes = brandUser.updateProductVariationAttributes(
            productToken = productToken,
            variationAttributes = listOf(
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "colour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = attribute.token,
                    ),
                    variationValuesAndAttributeValues = listOf(
                        ProductVariationValueTaxonomyAttributeValues(
                            productVariationValue = "red",
                            taxonomyAttributeValues = listOf(
                                ProductTaxonomyAttributeValue(
                                    token = redAttributeValue.token!!,
                                ),
                                ProductTaxonomyAttributeValue(
                                    token = greenAttributeValue.token!!,
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        ).variationAttributes

        assertThat(variantAttributes).hasSize(1)

        assertThat(variantAttributes.single().taxonomyAttribute?.name).isEqualTo("Color")

        with(variantAttributes.flatMap { it.variationValuesAndAttributeValues }) {
            val attributeValue = this.map { variantAttributeValues ->
                variantAttributeValues.productVariationValue to variantAttributeValues.taxonomyAttributeValues.map {
                    it.token to it.value_
                }
            }.single()
            assertThat(attributeValue.first).isEqualTo("red")
            assertThat(attributeValue.second).containsExactlyInAnyOrder(
                redAttributeValue.token!! to "Red",
                greenAttributeValue.token!! to "Green",
            )
        }
    }

    @Test
    fun `updating attribute values deletes hanging values`() {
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
                            productVariationValue = "red",
                            taxonomyAttributeValues = listOf(
                                ProductTaxonomyAttributeValue(
                                    token = redAttributeValue.token!!,
                                ),
                            ),
                        ),
                    ),
                ),
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "colour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = attribute.token,
                    ),
                    variationValuesAndAttributeValues = listOf(
                        ProductVariationValueTaxonomyAttributeValues(
                            productVariationValue = "blue",
                            taxonomyAttributeValues = listOf(
                                ProductTaxonomyAttributeValue(
                                    token = blueAttributeValue.token!!,
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        ).variationAttributes

        val variantAttributes = brandUser.updateProductVariationAttributes(
            productToken = productToken,
            variationAttributes = listOf(
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "colour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = attribute.token,
                    ),
                    variationValuesAndAttributeValues = listOf(
                        ProductVariationValueTaxonomyAttributeValues(
                            productVariationValue = "red",
                            taxonomyAttributeValues = listOf(
                                ProductTaxonomyAttributeValue(
                                    token = redAttributeValue.token!!,
                                ),
                            ),
                        ),
                    ),
                ),
                // Don't specify anything for the blue variation
            ),
        ).variationAttributes

        transactor.callPrimary { session ->
            val dbEntities = listAllVariantAttributeValues(session, includeDeleted = false)
            assertThat(dbEntities).hasSize(1)

            with(dbEntities.filter { it.productVariationName == "colour" && it.productVariationValue == "red" }) {
                assertThat(this).hasSize(1)
                assertThat(this.map { it.taxonomyAttributeValue.value }).containsExactlyInAnyOrder(
                    "Red",
                )
            }
        }
        with(variantAttributes.flatMap { it.variationValuesAndAttributeValues }) {
            assertThat(this).hasSize(1)
            assertThat(this.map { it.productVariationValue to it.taxonomyAttributeValues.map { it.token } })
                .usingRecursiveComparison()
                .ignoringCollectionOrder()
                .isEqualTo(
                    listOf(
                        "red" to listOf(redAttributeValue.token!!),
                    ),
                )
        }
    }

    @Test
    fun `adding attribute values deletes and prevents new product level attributes values`() {
        // Add product level attribute Color
        val (attributeToAdd, valuesToAdd) = transactor.callPrimaryReadOnly { session ->
            val attribute = CatalogsTaxonomyQueries.findAttributeByToken(session, attribute.token!!.toToken())
            val values = attribute.taxonomyAttributeValues.map { it.toProductTaxonomyAttributeValue(wireAdapter) }
                .subList(0, 2)
            Pair(attribute.toProductTaxonomyAttribute(wireAdapter), values)
        }
        // Add product level attribute Scent
        val (scentAttributeToAdd, scentValuesToAdd) = transactor.callPrimaryReadOnly { session ->
            val attribute = CatalogsTaxonomyQueries.findAttributeByToken(session, scentAttribute.token!!.toToken())
            val values = attribute.taxonomyAttributeValues.map { it.toProductTaxonomyAttributeValue(wireAdapter) }
            Pair(attribute.toProductTaxonomyAttribute(wireAdapter), values)
        }
        brandUser.updateProduct(
            product.copy(
                attributeValues = listOf(
                    ProductTaxonomyAttributeValues(
                        attribute = attributeToAdd,
                        values = valuesToAdd,
                    ),
                    ProductTaxonomyAttributeValues(
                        attribute = scentAttributeToAdd,
                        values = scentValuesToAdd,
                    ),
                ),
            ),
        )
        val filledProductTags = brandUser.getProduct(productToken = productToken.id).attributeValues
        with(filledProductTags.single { it.attribute!!.name == "Color" }) {
            assertThat(values.map { it.value_ }).containsExactlyInAnyOrder("Red", "Green")
        }
        with(filledProductTags.single { it.attribute!!.name == "Scent" }) {
            assertThat(values.map { it.value_ }).containsExactlyInAnyOrder("Fruity", "Stinky")
        }

        // Add variant level attribute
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
                            productVariationValue = "red",
                            taxonomyAttributeValues = listOf(
                                ProductTaxonomyAttributeValue(
                                    token = redAttributeValue.token!!,
                                ),
                            ),
                        ),
                    ),
                ),
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "colour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = attribute.token,
                    ),
                    variationValuesAndAttributeValues = listOf(
                        ProductVariationValueTaxonomyAttributeValues(
                            productVariationValue = "blue",
                            taxonomyAttributeValues = listOf(
                                ProductTaxonomyAttributeValue(
                                    token = blueAttributeValue.token!!,
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        ).variationAttributes

        // Verify that product level attributes were deleted
        val productTagsAfterDeletion = brandUser.getProduct(productToken = productToken.id).attributeValues
        with(productTagsAfterDeletion.single()) {
            assertThat(values.map { it.value_ }).containsExactlyInAnyOrder("Fruity", "Stinky")
        }

        // Try adding product level attributes
        brandUser.updateProduct(
            product.copy(
                attributeValues = listOf(
                    ProductTaxonomyAttributeValues(
                        attribute = attributeToAdd,
                        values = valuesToAdd,
                    ),
                    ProductTaxonomyAttributeValues(
                        attribute = scentAttributeToAdd,
                        values = scentValuesToAdd,
                    ),
                ),
            ),
        )

        // Verify that product level attributes were not added
        val productTagsAfterTryingToAdd = brandUser.getProduct(productToken = productToken.id).attributeValues
        with(productTagsAfterTryingToAdd.single()) {
            assertThat(values.map { it.value_ }).containsExactlyInAnyOrder("Fruity", "Stinky")
        }
    }

    @Test
    fun `variant attributes can be created without values`() {
        val variantAttributes = brandUser.updateProductVariationAttributes(
            productToken = productToken,
            variationAttributes = listOf(
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "colour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = attribute.token,
                    ),
                ),
            ),
        ).variationAttributes

        transactor.callPrimary { session ->
            val dbEntities = listAllVariantAttributes(session, includeDeleted = true)
            assertThat(dbEntities).hasSize(1)
            with(dbEntities.single()) {
                assertThat(this.deleted).isFalse()
                assertThat(this.productVariationName).isEqualTo("colour")
                assertThat(this.taxonomyAttribute.token.id).isEqualTo(attribute.token)
            }
        }
        assertThat(variantAttributes).hasSize(1)
        with(variantAttributes.single()) {
            assertThat(this.taxonomyAttribute?.token).isEqualTo(attribute.token)
            assertThat(this.productVariationName).isEqualTo("colour")
            assertThat(this.variationValuesAndAttributeValues).isEmpty()
        }
    }

    @Test
    fun `variant attributes can be updated`() {
        brandUser.updateProductVariationAttributes(
            productToken = productToken,
            variationAttributes = listOf(
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "colour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = attribute.token,
                    ),
                ),
            ),
        ).variationAttributes

        // Set the same variant to a different attribute
        val variantAttributes = brandUser.updateProductVariationAttributes(
            productToken = productToken,
            variationAttributes = listOf(
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "colour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = scentAttribute.token,
                    ),
                ),
            ),
        ).variationAttributes

        transactor.callPrimary { session ->
            val dbEntities = listAllVariantAttributes(session, includeDeleted = true)
            assertThat(dbEntities).hasSize(1)
            with(dbEntities.single()) {
                assertThat(this.deleted).isFalse()
                assertThat(this.productVariationName).isEqualTo("colour")
                assertThat(this.taxonomyAttribute.token.id).isEqualTo(scentAttribute.token)
            }
        }
        assertThat(variantAttributes).hasSize(1)
        with(variantAttributes.single()) {
            assertThat(this.taxonomyAttribute?.token).isEqualTo(scentAttribute.token)
            assertThat(this.productVariationName).isEqualTo("colour")
            assertThat(this.variationValuesAndAttributeValues).isEmpty()
        }
    }

    @Test
    fun `hanging variant attributes references are deleted`() {
        brandUser.updateProductVariationAttributes(
            productToken = productToken,
            variationAttributes = listOf(
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "colour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = attribute.token,
                    ),
                ),
            ),
        ).variationAttributes

        // Set a different variant to a different attribute
        val variantAttributes = brandUser.updateProductVariationAttributes(
            productToken = productToken,
            variationAttributes = listOf(
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "scent",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = scentAttribute.token,
                    ),
                ),
            ),
        ).variationAttributes

        transactor.callPrimary { session ->
            val dbEntities = listAllVariantAttributes(session, includeDeleted = true)
            assertThat(dbEntities).hasSize(2)
            with(dbEntities.single { it.productVariationName == "scent" }) {
                assertThat(this.deleted).isFalse()
                assertThat(this.productVariationName).isEqualTo("scent")
                assertThat(this.taxonomyAttribute.token.id).isEqualTo(scentAttribute.token)
            }
            with(dbEntities.single { it.productVariationName == "colour" }) {
                assertThat(this.deleted).isTrue()
                assertThat(this.productVariationName).isEqualTo("colour")
                assertThat(this.taxonomyAttribute.token.id).isEqualTo(attribute.token)
            }
        }
        assertThat(variantAttributes).hasSize(1)
        with(variantAttributes.single()) {
            assertThat(this.taxonomyAttribute?.token).isEqualTo(scentAttribute.token)
            assertThat(this.productVariationName).isEqualTo("scent")
            assertThat(this.variationValuesAndAttributeValues).isEmpty()
        }
    }

    @Test
    fun `variant attributes can be undeleted are deleted`() {
        brandUser.updateProductVariationAttributes(
            productToken = productToken,
            variationAttributes = listOf(
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "colour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = attribute.token,
                    ),
                ),
            ),
        ).variationAttributes

        // Delete the attribute
        brandUser.updateProductVariationAttributes(
            productToken = productToken,
            variationAttributes = listOf(),
        ).variationAttributes

        transactor.callPrimary { session ->
            val dbEntities = listAllVariantAttributes(session, includeDeleted = true)
            assertThat(dbEntities.single().deleted).isTrue()
            assertThat(dbEntities.single().productVariationName).isEqualTo("colour")
            assertThat(dbEntities.single().taxonomyAttribute.token.id).isEqualTo(attribute.token)
        }

        // Undelete the attribute
        brandUser.updateProductVariationAttributes(
            productToken = productToken,
            variationAttributes = listOf(
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "colour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = attribute.token,
                    ),
                ),
            ),
        ).variationAttributes

        transactor.callPrimary { session ->
            val dbEntities = listAllVariantAttributes(session, includeDeleted = true)
            assertThat(dbEntities.single().deleted).isFalse()
            assertThat(dbEntities.single().productVariationName).isEqualTo("colour")
            assertThat(dbEntities.single().taxonomyAttribute.token.id).isEqualTo(attribute.token)
        }
    }

    @Test
    fun `variant attributes that differ by case will undelete`() {
        brandUser.updateProductVariationAttributes(
            productToken = productToken,
            variationAttributes = listOf(
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "colour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = attribute.token,
                    ),
                ),
            ),
        ).variationAttributes

        // Delete the attribute
        brandUser.updateProductVariationAttributes(
            productToken = productToken,
            variationAttributes = listOf(),
        ).variationAttributes

        transactor.callPrimary { session ->
            val dbEntities = listAllVariantAttributes(session, includeDeleted = true)
            assertThat(dbEntities.single().deleted).isTrue()
            assertThat(dbEntities.single().productVariationName).isEqualTo("colour")
            assertThat(dbEntities.single().taxonomyAttribute.token.id).isEqualTo(attribute.token)
        }

        // Undelete the attribute
        brandUser.updateProductVariationAttributes(
            productToken = productToken,
            variationAttributes = listOf(
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "Colour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = attribute.token,
                    ),
                ),
            ),
        ).variationAttributes

        transactor.callPrimary { session ->
            val dbEntities = listAllVariantAttributes(session, includeDeleted = true)
            assertThat(dbEntities.single().deleted).isFalse()
            assertThat(dbEntities.single().productVariationName).isEqualTo("Colour")
            assertThat(dbEntities.single().taxonomyAttribute.token.id).isEqualTo(attribute.token)
        }
    }

    @Test
    fun `variant attribute values can be undeleted`() {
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
                            productVariationValue = "red",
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
                            productVariationValue = "red",
                            taxonomyAttributeValues = listOf(
                                ProductTaxonomyAttributeValue(
                                    token = blueAttributeValue.token!!,
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )

        val variantAttributes = brandUser.updateProductVariationAttributes(
            productToken = productToken,
            variationAttributes = listOf(
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "colour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = attribute.token,
                    ),
                    variationValuesAndAttributeValues = listOf(
                        ProductVariationValueTaxonomyAttributeValues(
                            productVariationValue = "red",
                            taxonomyAttributeValues = listOf(
                                ProductTaxonomyAttributeValue(
                                    token = redAttributeValue.token!!,
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        ).variationAttributes

        transactor.callPrimary { session ->
            val dbEntities = listAllVariantAttributeValues(session, includeDeleted = true)

            val results = dbEntities.map { it.taxonomyAttributeValue.value to it.deleted }
            assertThat(results).containsExactlyInAnyOrder(
                "Red" to false,
                "Blue" to true,
            )
        }
        with(variantAttributes.flatMap { it.variationValuesAndAttributeValues }) {
            assertThat(this).hasSize(1)
            assertThat(this.map { it.productVariationValue to it.taxonomyAttributeValues.map { it.token } })
                .usingRecursiveComparison()
                .ignoringCollectionOrder()
                .isEqualTo(
                    listOf(
                        "red" to listOf(redAttributeValue.token!!),
                    ),
                )
        }
    }

    @Test
    fun `get endpoint supports multiple products`() {
        val productToken2 = productBuilderProvider.get()
            .addVariations("colour", "red", "blue")
            .setTaxonomyType("Bath Caddy")
            .build(brand).token!!.toToken<PRODUCT>()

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
                            productVariationValue = "red",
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

        brandUser.updateProductVariationAttributes(
            productToken = productToken2,
            variationAttributes = listOf(
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "scent",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = scentAttribute.token,
                    ),
                    variationValuesAndAttributeValues = listOf(
                        ProductVariationValueTaxonomyAttributeValues(
                            productVariationValue = "lavender",
                        ),
                    ),
                ),
            ),
        )

        val response = brandUser.getProductsVariationAttributes(
            productToken,
            productToken2,
        ).productResults

        val shrunkResponse = response.map { result ->
            result.productToken to result.variationAttributes.map {
                it.productVariationName to it.taxonomyAttribute?.token
            }
        }
        assertThat(shrunkResponse)
            .containsExactlyInAnyOrder(
                productToken.id to listOf(
                    "colour" to attribute.token,
                ),
                productToken2.id to listOf(
                    "scent" to scentAttribute.token,
                ),
            )
    }

    @Test
    fun `optimistic lock version change causes throw`() {
        brandUser.updateProductVariationAttributes(
            productToken = productToken,
            variationAttributes = listOf(
                ProductVariationMapTaxonomyAttributes(
                    productVariationName = "colour",
                    taxonomyAttribute = ProductTaxonomyAttribute(
                        token = attribute.token,
                    ),
                ),
            ),
        )

        assertThatThrownBy {
            productVariationAttributeEditor.updateProductVariationAttributes(
                productToken = productToken,
                requestedAttributeValues = listOf(
                    ProductVariationMapTaxonomyAttributes(
                        productVariationName = "colour",
                        taxonomyAttribute = ProductTaxonomyAttribute(
                            token = attribute.token,
                        ),
                    ),
                ),
                expectedOptimisticLockVersion = 0,
            )
        }.isInstanceOf(OptimisticLockException::class.java)

        assertThatThrownBy {
            productVariationAttributeEditor.updateProductVariationAttributes(
                productToken = productToken,
                requestedAttributeValues = listOf(
                    ProductVariationMapTaxonomyAttributes(
                        productVariationName = "colour",
                        taxonomyAttribute = ProductTaxonomyAttribute(
                            token = attribute.token,
                        ),
                    ),
                ),
                expectedOptimisticLockVersion = 2,
            )
        }.isInstanceOf(OptimisticLockException::class.java)

        assertThatCode {
            productVariationAttributeEditor.updateProductVariationAttributes(
                productToken = productToken,
                requestedAttributeValues = listOf(
                    ProductVariationMapTaxonomyAttributes(
                        productVariationName = "colour",
                        taxonomyAttribute = ProductTaxonomyAttribute(
                            token = attribute.token,
                        ),
                    ),
                ),
                expectedOptimisticLockVersion = 1,
            )
        }.doesNotThrowAnyException()
    }

    private fun listAllVariantAttributes(
        session: ReadSession,
        includeDeleted: Boolean = true,
    ): List<DbCatalogProductVariationMapEntryAttribute> {
        return session.withoutIndexChecking {
            session.createYawnCriteria(
                DbCatalogProductVariationMapEntryAttributeTable,
            ) { entryAttributes ->
                if (!includeDeleted) {
                    addEq(entryAttributes.deleted, false)
                }
            }.list()
        }
    }

    private fun listAllVariantAttributeValues(
        session: ReadSession,
        includeDeleted: Boolean = true,
    ): List<DbCatalogProductVariationMapEntryValueAttributeValue> {
        return session.withoutIndexChecking {
            session.createYawnCriteria(
                DbCatalogProductVariationMapEntryValueAttributeValueTable,
            ) { valueAttributes ->
                if (!includeDeleted) {
                    addEq(valueAttributes.deleted, false)
                }
            }.list()
        }
    }
}
