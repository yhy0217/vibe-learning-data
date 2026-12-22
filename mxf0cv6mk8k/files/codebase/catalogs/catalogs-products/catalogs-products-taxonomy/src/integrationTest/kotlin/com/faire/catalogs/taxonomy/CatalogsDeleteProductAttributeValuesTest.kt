package com.faire.catalogs.taxonomy

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test_scenario.CatalogsProductWithAttributesTestScenario
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.products.taxonomy.updateTaxonomyAttribute
import com.faire.products.taxonomy.updateTaxonomyAttributeValue
import com.faire.products.taxonomy.updateTaxonomyTypeAttributeValue
import com.faire.proto.data.Product
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Exercise the hibernate listener and the resulting interaction to clean up the product attribute values
 * when attributes, values, or types are deleted.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.NAVIGATION_INFRASTRUCTURE)
internal class CatalogsDeleteProductAttributeValuesTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsProductWithAttributesTestScenario.Factory

    @Inject
    private lateinit var productTaxonomyAttributeTestUtils: ProductTaxonomyAttributeTestUtils

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var adminUser: AdminUserTester
    private lateinit var catalogsOwnedProduct: Product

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
        catalogsOwnedProduct = testScenario.product

        scentAttribute = testScenario.scentAttribute
        fruityAttributeValue = testScenario.fruityAttributeValue
        attribute = testScenario.attribute
        attributeValues = testScenario.attributeValues
        redAttributeValue = testScenario.redAttributeValue
        greenAttributeValue = testScenario.greenAttributeValue
        blueAttributeValue = testScenario.blueAttributeValue

        // both have attributes
        productTaxonomyAttributeTestUtils.addBrandAttributeValuesToProduct(
            catalogsOwnedProduct,
            listOf(redAttributeValue, fruityAttributeValue),
        )
    }

    @Test
    @RunJobs
    fun `deleting an attribute value deletes the associations with products`() {
        transactor.callPrimaryReadOnly { session ->
            val dbCatalogsOwnedProduct = ProductQueries.findByToken(session, catalogsOwnedProduct.token!!.toToken())
            val nonDeletedTaxonomyAttributes = dbCatalogsOwnedProduct.getTaxonomyAttributeValues(false)
                .map { it.taxonomyAttributeValueToken }
            assertThat(nonDeletedTaxonomyAttributes).containsExactlyInAnyOrder(
                redAttributeValue.token!!.toToken(),
                fruityAttributeValue.token!!.toToken(),
            )
        }

        // delete an attribute; job handler queries product_taxonomy_attribute_values by attribute token (no index)
        serviceEventFixture.updateTaxonomyAttributeValue(
            fruityAttributeValue.token!!.toToken(),
        ) { event ->
            event.copy(
                deleted = true,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbCatalogsOwnedProduct = ProductQueries.findByToken(session, catalogsOwnedProduct.token!!.toToken())
            val nonDeletedTaxonomyAttributes = dbCatalogsOwnedProduct.getTaxonomyAttributeValues(false)
                .map { it.taxonomyAttributeValueToken }
            assertThat(nonDeletedTaxonomyAttributes).containsExactly(redAttributeValue.token!!.toToken())
        }
    }

    @Test
    @RunJobs
    fun `deleting an attribute deletes the associations with products`() {
        transactor.callPrimaryReadOnly { session ->
            val dbCatalogsOwnedProduct = ProductQueries.findByToken(session, catalogsOwnedProduct.token!!.toToken())
            val nonDeletedTaxonomyAttributes = dbCatalogsOwnedProduct.getTaxonomyAttributeValues(false)
                .map { it.taxonomyAttributeValueToken }
            assertThat(nonDeletedTaxonomyAttributes).containsExactlyInAnyOrder(
                redAttributeValue.token!!.toToken(),
                fruityAttributeValue.token!!.toToken(),
            )
        }

        // delete an attribute; job handler queries product_taxonomy_attribute_values by attribute token (no index)
        serviceEventFixture.updateTaxonomyAttribute(
            scentAttribute.token!!.toToken(),
        ) { event ->
            event.copy(
                deleted = true,
            )
        }

        // The entire scent attribute is gone, but the colour remains.
        transactor.callPrimaryReadOnly { session ->
            val dbCatalogsOwnedProduct = ProductQueries.findByToken(session, catalogsOwnedProduct.token!!.toToken())
            val nonDeletedTaxonomyAttributes = dbCatalogsOwnedProduct.getTaxonomyAttributeValues(false)
                .map { it.taxonomyAttributeValueToken }
            assertThat(nonDeletedTaxonomyAttributes).containsExactly(redAttributeValue.token!!.toToken())
        }
    }

    @Test
    @RunJobs
    fun `deleting an type attribute value deletes the associations with products`() {
        transactor.callPrimaryReadOnly { session ->
            val dbCatalogsOwnedProduct = ProductQueries.findByToken(session, catalogsOwnedProduct.token!!.toToken())
            val nonDeletedTaxonomyAttributes = dbCatalogsOwnedProduct.getTaxonomyAttributeValues(false)
                .map { it.taxonomyAttributeValueToken }
            assertThat(nonDeletedTaxonomyAttributes).containsExactlyInAnyOrder(
                redAttributeValue.token!!.toToken(),
                fruityAttributeValue.token!!.toToken(),
            )
        }

        // delete the type attribute value such that the attribute value can no longer be associated with this type
        serviceEventFixture.updateTaxonomyTypeAttributeValue(
            taxonomyTypeToken = catalogsOwnedProduct.taxonomyType!!.token!!.toToken(),
            taxonomyAttributeToken = attribute.token!!.toToken(),
            taxonomyAttributeValueToken = redAttributeValue.token!!.toToken(),
        ) { event ->
            event.copy(
                deleted = true,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbCatalogsOwnedProduct = ProductQueries.findByToken(session, catalogsOwnedProduct.token!!.toToken())
            val nonDeletedTaxonomyAttributes = dbCatalogsOwnedProduct.getTaxonomyAttributeValues(false)
                .map { it.taxonomyAttributeValueToken }
            assertThat(nonDeletedTaxonomyAttributes).containsExactly(fruityAttributeValue.token!!.toToken())
        }
    }
}
