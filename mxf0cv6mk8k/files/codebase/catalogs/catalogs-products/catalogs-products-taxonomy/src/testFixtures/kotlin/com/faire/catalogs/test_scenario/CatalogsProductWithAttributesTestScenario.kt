package com.faire.catalogs.test_scenario

import com.faire.brands.BrandEvent
import com.faire.catalogs.taxonomy.createTaxonomyAttributeValues
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createTaxonomyTypeAttributeValue
import com.faire.proto.data.Product
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.data.UserRole
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

class CatalogsProductWithAttributesTestScenario internal constructor(
    val brand: BrandEvent,
    val brandUser: BrandUserTester,
    val adminUser: AdminUserTester,
    val productToken: Token<PRODUCT>,
    val product: Product,
    val scentAttribute: TaxonomyAttribute,
    val fruityAttributeValue: TaxonomyAttributeValue,
    val attribute: TaxonomyAttribute,
    val attributeValues: List<TaxonomyAttributeValue>,
    val redAttributeValue: TaxonomyAttributeValue,
    val greenAttributeValue: TaxonomyAttributeValue,
    val blueAttributeValue: TaxonomyAttributeValue,
    val colorTaxonomyAttribute: ProductTaxonomyAttribute,
) : TestScenario {

    @Singleton
    class Factory @Inject internal constructor(
        private val adminUserTesterFactory: AdminUserTester.Factory,
        private val brandUserTesterFactory: BrandUserTester.Factory,
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val productBuilderProvider: Provider<ProductBuilder>,
        private val taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils,
        private val serviceEventFixture: ServiceEventFixture,
    ) : TestScenarioFactory<CatalogsProductWithAttributesTestScenario>() {

        override fun create(): CatalogsProductWithAttributesTestScenario {
            val brand = brandBuilderProvider.get().build()
            val brandUser = brandUserTesterFactory.signUp(brand)
            taxonomyTypeTestUtils.createTaxonomiesForTest()
            val adminUser = adminUserTesterFactory.create(
                additionalRoles = listOf(UserRole.TAXONOMY_EDITOR),
            )

            // Create attribute and values
            val colorResponse = adminUser.createTaxonomyAttributeValues(
                attributeName = "Color",
                attributeValues = listOf("Red", "Green", "Blue"),
                maxNumberOfValues = 2,
            )

            val attribute = colorResponse.first
            val attributeValues = colorResponse.second
            val redAttributeValue = attributeValues[0]
            val greenAttributeValue = attributeValues[1]
            val blueAttributeValue = attributeValues[2]

            val scentResponse = adminUser.createTaxonomyAttributeValues(
                attributeName = "Scent",
                attributeValues = listOf("Fruity", "Stinky"),
            )
            val scentAttribute = scentResponse.first
            val fruityAttributeValue = scentResponse.second[0]

            // Create product with variation
            val product = productBuilderProvider.get()
                .addVariations("colour", "red", "blue")
                .setTaxonomyType("Bath Caddy")
                .build(brand)
            val productToken = product.token!!.toToken<PRODUCT>()
            for ((attribute, values) in listOf(colorResponse, scentResponse)) {
                for (value in values) {
                    serviceEventFixture.createTaxonomyTypeAttributeValue(
                        version = 1L,
                        taxonomyTypeToken = product.taxonomyType!!.token!!.toToken(),
                        taxonomyAttributeToken = attribute.token!!.toToken(),
                        taxonomyAttributeValueToken = value.token!!.toToken(),
                        deleted = false,
                    )
                }
            }

            val colorTaxonomyAttribute = ProductTaxonomyAttribute(
                token = attribute.token,
                slug = "ta-color",
                name = "Color",
                displayOnProductPage = false,
                displayAsPill = false,
                type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
                maxNumberOfValues = 2,
            )

            return CatalogsProductWithAttributesTestScenario(
                brand = brand,
                brandUser = brandUser,
                adminUser = adminUser,
                productToken = productToken,
                product = product,
                scentAttribute = scentAttribute,
                fruityAttributeValue = fruityAttributeValue,
                attribute = attribute,
                attributeValues = attributeValues,
                redAttributeValue = redAttributeValue,
                greenAttributeValue = greenAttributeValue,
                blueAttributeValue = blueAttributeValue,
                colorTaxonomyAttribute = colorTaxonomyAttribute,
            )
        }
    }
}
