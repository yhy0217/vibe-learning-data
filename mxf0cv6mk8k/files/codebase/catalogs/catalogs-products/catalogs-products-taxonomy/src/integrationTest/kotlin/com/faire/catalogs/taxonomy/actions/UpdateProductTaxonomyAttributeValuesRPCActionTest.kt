package com.faire.catalogs.taxonomy.actions

import com.faire.api.InternalServiceException
import com.faire.api.common.unwrapGrpcAsApiExceptionIfPossible
import com.faire.api.isInstanceOf
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.DbCatalogProductTaxonomyAttributeValueTable
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.UpdateProductTaxonomyAttributeValuesRequest
import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeTestUtils
import com.faire.catalogs.taxonomy.createTaxonomyAttributeValues
import com.faire.catalogs.taxonomy.linkAttributeValuesToTaxonomyType
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductAttributeValueSource.ADMIN_TAG
import com.faire.proto.data.ProductAttributeValueSource.BRAND_TAG
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttribute.DataSource.ALL
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.data.UserRole
import com.faire.scenario.TestScenarioFactory
import com.faire.scenario.TestScenarioRunner
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.scenario.TestScenario as BaseTestScenario

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class UpdateProductTaxonomyAttributeValuesRPCActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: UpdateProductTaxonomyAttributeValuesRPCActionTest.TestScenario.Factory

    private lateinit var adminUser: AdminUserTester
    private lateinit var bathCaddyColorAttribute: TaxonomyAttribute
    private lateinit var bathCaddyColorAttributeValues: List<TaxonomyAttributeValue>
    private lateinit var redAttributeValue: TaxonomyAttributeValue
    private lateinit var greenAttributeValue: TaxonomyAttributeValue
    private lateinit var blueAttributeValue: TaxonomyAttributeValue
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        adminUser = testScenario.adminUser
        productToken = testScenario.productToken
        bathCaddyColorAttribute = testScenario.bathCaddyColorAttribute
        bathCaddyColorAttributeValues = testScenario.bathCaddyColorAttributeValues
        redAttributeValue = testScenario.redAttributeValue
        greenAttributeValue = testScenario.greenAttributeValue
        blueAttributeValue = testScenario.blueAttributeValue
    }

    @Test
    fun `test successful update of taxonomy attribute values`() {
        // Arrange - product starts with Red as BRAND_TAG
        val greenToken = greenAttributeValue.token!!
        val blueToken = blueAttributeValue.token!!

        val request = UpdateProductTaxonomyAttributeValuesRequest(
            productToken = productToken.id,
            attributeValueTokens = listOf(greenToken, blueToken),
            source = ADMIN_TAG,
        )

        // Act
        val response = catalogsRPCServiceClient.UpdateProductTaxonomyAttributeValues().executeBlocking(request)

        // Assert
        assertThat(response).isNotNull()

        // Verify database state
        transactor.callPrimaryReadOnly { session ->
            val dbProductTaxonomyAttributeValues = session
                .createYawnCriteria(DbCatalogProductTaxonomyAttributeValueTable) { productTaxonomyAttributeValue ->
                    addEq(productTaxonomyAttributeValue.productToken, productToken)
                    addEq(productTaxonomyAttributeValue.deleted, false)
                }.list()

            // Should have 3 active entries: Red (BRAND_TAG) + Green (ADMIN_TAG) + Blue (ADMIN_TAG)
            assertThat(dbProductTaxonomyAttributeValues).hasSize(3)

            val adminTagValues = dbProductTaxonomyAttributeValues.filter { it.source == ADMIN_TAG }
            assertThat(adminTagValues).hasSize(2)
            assertThat(adminTagValues.map { it.taxonomyAttributeValueToken })
                .containsExactlyInAnyOrder(greenToken.toToken<TAXONOMY_ATTRIBUTE_VALUE>(), blueToken.toToken<TAXONOMY_ATTRIBUTE_VALUE>())

            val brandTagValues = dbProductTaxonomyAttributeValues.filter { it.source == BRAND_TAG }
            assertThat(brandTagValues).hasSize(1)
            assertThat(brandTagValues.first().taxonomyAttributeValueToken).isEqualTo(redAttributeValue.token!!.toToken<TAXONOMY_ATTRIBUTE_VALUE>())
        }
    }

    @Test
    fun `test unlinking previous attribute values when replaced`() {
        // Arrange - product starts with Red as BRAND_TAG
        val redToken = redAttributeValue.token!!
        val greenToken = greenAttributeValue.token!!
        val blueToken = blueAttributeValue.token!!

        // First, add Red as ADMIN_TAG
        val initialRequest = UpdateProductTaxonomyAttributeValuesRequest(
            productToken = productToken.id,
            attributeValueTokens = listOf(redToken),
            source = ADMIN_TAG,
        )
        catalogsRPCServiceClient.UpdateProductTaxonomyAttributeValues().executeBlocking(initialRequest)

        // Verify Red is linked as ADMIN_TAG
        transactor.callPrimaryReadOnly { session ->
            val dbValues = session
                .createYawnCriteria(DbCatalogProductTaxonomyAttributeValueTable) { productTaxonomyAttributeValue ->
                    addEq(productTaxonomyAttributeValue.productToken, productToken)
                    addEq(productTaxonomyAttributeValue.source, ADMIN_TAG)
                    addEq(productTaxonomyAttributeValue.deleted, false)
                }.list()

            assertThat(dbValues).hasSize(1)
            assertThat(dbValues.first().taxonomyAttributeValueToken).isEqualTo(redToken.toToken<TAXONOMY_ATTRIBUTE_VALUE>())
        }

        // Act - Replace with Green and Blue as ADMIN_TAG
        val replaceRequest = UpdateProductTaxonomyAttributeValuesRequest(
            productToken = productToken.id,
            attributeValueTokens = listOf(greenToken, blueToken),
            source = ADMIN_TAG,
        )
        catalogsRPCServiceClient.UpdateProductTaxonomyAttributeValues().executeBlocking(replaceRequest)

        // Assert - Red (ADMIN_TAG) should be deleted, Green and Blue should be active
        transactor.callPrimaryReadOnly { session ->
            val activeAdminTagValues = session
                .createYawnCriteria(DbCatalogProductTaxonomyAttributeValueTable) { productTaxonomyAttributeValue ->
                    addEq(productTaxonomyAttributeValue.productToken, productToken)
                    addEq(productTaxonomyAttributeValue.source, ADMIN_TAG)
                    addEq(productTaxonomyAttributeValue.deleted, false)
                }.list()

            // Should have 2 active ADMIN_TAG entries: Green and Blue
            assertThat(activeAdminTagValues).hasSize(2)
            assertThat(activeAdminTagValues.map { it.taxonomyAttributeValueToken })
                .containsExactlyInAnyOrder(greenToken.toToken<TAXONOMY_ATTRIBUTE_VALUE>(), blueToken.toToken<TAXONOMY_ATTRIBUTE_VALUE>())

            val deletedAdminTagValues = session
                .createYawnCriteria(DbCatalogProductTaxonomyAttributeValueTable) { productTaxonomyAttributeValue ->
                    addEq(productTaxonomyAttributeValue.productToken, productToken)
                    addEq(productTaxonomyAttributeValue.source, ADMIN_TAG)
                    addEq(productTaxonomyAttributeValue.deleted, true)
                }.list()

            // Should have 1 deleted ADMIN_TAG entry: Red
            assertThat(deletedAdminTagValues).hasSize(1)
            assertThat(deletedAdminTagValues.first().taxonomyAttributeValueToken).isEqualTo(redToken.toToken<TAXONOMY_ATTRIBUTE_VALUE>())

            // Verify BRAND_TAG Red is still active
            val brandTagValues = session
                .createYawnCriteria(DbCatalogProductTaxonomyAttributeValueTable) { productTaxonomyAttributeValue ->
                    addEq(productTaxonomyAttributeValue.productToken, productToken)
                    addEq(productTaxonomyAttributeValue.source, BRAND_TAG)
                    addEq(productTaxonomyAttributeValue.deleted, false)
                }.list()

            assertThat(brandTagValues).hasSize(1)
            assertThat(brandTagValues.first().taxonomyAttributeValueToken).isEqualTo(redToken.toToken<TAXONOMY_ATTRIBUTE_VALUE>())
        }
    }

    @Test
    fun `test idempotency - re-linking already linked attribute values`() {
        // Arrange - product starts with Red as BRAND_TAG
        val redToken = redAttributeValue.token!!

        val request = UpdateProductTaxonomyAttributeValuesRequest(
            productToken = productToken.id,
            attributeValueTokens = listOf(redToken),
            source = ADMIN_TAG,
        )

        // Act - Call twice with same request
        catalogsRPCServiceClient.UpdateProductTaxonomyAttributeValues().executeBlocking(request)
        catalogsRPCServiceClient.UpdateProductTaxonomyAttributeValues().executeBlocking(request)

        // Assert - Should still have exactly one ADMIN_TAG entry
        transactor.callPrimaryReadOnly { session ->
            val dbValues = session
                .createYawnCriteria(DbCatalogProductTaxonomyAttributeValueTable) { productTaxonomyAttributeValue ->
                    addEq(productTaxonomyAttributeValue.productToken, productToken)
                    addEq(productTaxonomyAttributeValue.source, ADMIN_TAG)
                    addEq(productTaxonomyAttributeValue.deleted, false)
                }.list()

            assertThat(dbValues).hasSize(1)
            assertThat(dbValues.first().taxonomyAttributeValueToken).isEqualTo(redToken.toToken<TAXONOMY_ATTRIBUTE_VALUE>())
        }
    }

    @Test
    fun `test error handling for invalid product token`() {
        // Arrange
        val redToken = redAttributeValue.token!!

        val request = UpdateProductTaxonomyAttributeValuesRequest(
            productToken = "p_invalid_token_12345",
            attributeValueTokens = listOf(redToken),
            source = ADMIN_TAG,
        )

        // Act & Assert - Should throw exception for non-existent product
        assertThatThrownBy {
            catalogsRPCServiceClient.UpdateProductTaxonomyAttributeValues().executeBlocking(request)
        }.extracting { it.unwrapGrpcAsApiExceptionIfPossible().message }
            .asString()
            .contains("p_invalid_token_12345")
    }

    @Test
    fun `test error handling for invalid attribute value token`() {
        // Arrange
        val request = UpdateProductTaxonomyAttributeValuesRequest(
            productToken = productToken.id,
            attributeValueTokens = listOf("tav_invalid_token_12345"),
            source = ADMIN_TAG,
        )

        // Act & Assert - Should throw exception for non-existent attribute value
        assertThatThrownBy {
            catalogsRPCServiceClient.UpdateProductTaxonomyAttributeValues().executeBlocking(request)
        }.extracting { it.unwrapGrpcAsApiExceptionIfPossible() }
            .isInstanceOf<InternalServiceException>()
    }

    @Test
    fun `test empty attribute value tokens set`() {
        // Arrange - product starts with Red as BRAND_TAG
        val redToken = redAttributeValue.token!!

        // First add Red as ADMIN_TAG
        val initialRequest = UpdateProductTaxonomyAttributeValuesRequest(
            productToken = productToken.id,
            attributeValueTokens = listOf(redToken),
            source = ADMIN_TAG,
        )
        catalogsRPCServiceClient.UpdateProductTaxonomyAttributeValues().executeBlocking(initialRequest)

        // Act - Update with empty list (should unlink all ADMIN_TAG values)
        val emptyRequest = UpdateProductTaxonomyAttributeValuesRequest(
            productToken = productToken.id,
            attributeValueTokens = listOf(),
            source = ADMIN_TAG,
        )
        val response = catalogsRPCServiceClient.UpdateProductTaxonomyAttributeValues().executeBlocking(emptyRequest)

        // Assert
        assertThat(response).isNotNull()

        transactor.callPrimaryReadOnly { session ->
            val activeAdminTagValues = session
                .createYawnCriteria(DbCatalogProductTaxonomyAttributeValueTable) { productTaxonomyAttributeValue ->
                    addEq(productTaxonomyAttributeValue.productToken, productToken)
                    addEq(productTaxonomyAttributeValue.source, ADMIN_TAG)
                    addEq(productTaxonomyAttributeValue.deleted, false)
                }.list()

            // All ADMIN_TAG values should be deleted
            assertThat(activeAdminTagValues).isEmpty()

            // BRAND_TAG Red should still be active
            val brandTagValues = session
                .createYawnCriteria(DbCatalogProductTaxonomyAttributeValueTable) { productTaxonomyAttributeValue ->
                    addEq(productTaxonomyAttributeValue.productToken, productToken)
                    addEq(productTaxonomyAttributeValue.source, BRAND_TAG)
                    addEq(productTaxonomyAttributeValue.deleted, false)
                }.list()

            assertThat(brandTagValues).hasSize(1)
            assertThat(brandTagValues.first().taxonomyAttributeValueToken).isEqualTo(redToken.toToken<TAXONOMY_ATTRIBUTE_VALUE>())
        }
    }

    /**
     * Test scenario for UpdateProductTaxonomyAttributeValuesRPCAction tests.
     *
     * Sets up a Bath Caddy product with Color attribute (Red, Green, Blue) and
     * initializes the product with Red as a BRAND_TAG attribute value.
     */
    internal class TestScenario(
        val brand: BrandEvent,
        val adminUser: AdminUserTester,
        val product: Product,
        val productToken: Token<PRODUCT>,
        val bathCaddyColorAttribute: TaxonomyAttribute,
        val bathCaddyColorAttributeValues: List<TaxonomyAttributeValue>,
        val redAttributeValue: TaxonomyAttributeValue,
        val greenAttributeValue: TaxonomyAttributeValue,
        val blueAttributeValue: TaxonomyAttributeValue,
    ) : BaseTestScenario {

        @Singleton
        internal class Factory @Inject internal constructor(
            private val adminUserTesterFactory: AdminUserTester.Factory,
            private val brandBuilderProvider: Provider<BrandBuilder>,
            private val productBuilderProvider: Provider<ProductBuilder>,
            private val taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils,
            private val productTaxonomyAttributeTestUtils: ProductTaxonomyAttributeTestUtils,
        ) : TestScenarioFactory<UpdateProductTaxonomyAttributeValuesRPCActionTest.TestScenario>() {

            override fun create(): UpdateProductTaxonomyAttributeValuesRPCActionTest.TestScenario {
                // Set up taxonomy types
                taxonomyTypeTestUtils.createTaxonomiesForTest()

                // Create admin user with taxonomy editor role
                val adminUser = adminUserTesterFactory.create(
                    additionalRoles = listOf(UserRole.TAXONOMY_EDITOR),
                )

                // Create brand and product
                val brand = brandBuilderProvider.get().build()
                val product = productBuilderProvider.get().setTaxonomyType("Bath Caddy").build(brand)
                val productToken = product.token!!.toToken<PRODUCT>()

                // Create Color attribute with Red, Green, Blue values
                val (bathCaddyColorAttribute, bathCaddyColorAttributeValues) = adminUser.createTaxonomyAttributeValues(
                    attributeName = "Color",
                    attributeValues = listOf("Red", "Green", "Blue"),
                    dataSource = ALL,
                )

                val redAttributeValue = bathCaddyColorAttributeValues[0]
                val greenAttributeValue = bathCaddyColorAttributeValues[1]
                val blueAttributeValue = bathCaddyColorAttributeValues[2]

                // Map attribute to taxonomy type
                val taxonomyType = product.taxonomyType!!
                adminUser.linkAttributeValuesToTaxonomyType(
                    taxonomyType = taxonomyType,
                    attributeToken = bathCaddyColorAttribute.token!!,
                    attributeValueTokens = bathCaddyColorAttributeValues.map { it.token!! },
                )

                // Add initial brand attribute to the product (Red)
                productTaxonomyAttributeTestUtils.addBrandAttributeValuesToProduct(
                    product = product,
                    attributeValues = listOf(redAttributeValue),
                )

                return TestScenario(
                    brand = brand,
                    adminUser = adminUser,
                    product = product,
                    productToken = productToken,
                    bathCaddyColorAttribute = bathCaddyColorAttribute,
                    bathCaddyColorAttributeValues = bathCaddyColorAttributeValues,
                    redAttributeValue = redAttributeValue,
                    greenAttributeValue = greenAttributeValue,
                    blueAttributeValue = blueAttributeValue,
                )
            }
        }
    }
}
