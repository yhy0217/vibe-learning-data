package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductAttributeValueSource.ADMIN_DELETE_TAG
import com.faire.proto.data.ProductAttributeValueSource.GPT_TAG
import com.faire.proto.data.TaxonomyAttributeType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class TaxonomyQueriesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `keeps the attribute tokens of attributes deleted afterwards`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val deletedAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Material",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            deleted = true,
        )
        val cotton = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Material", value = "Cotton")
        createBrandTaggedValue(product.token, brand.token, deletedAttribute.token, cotton.token)

        assertThat(getAttributeTokens(listOf(product.token))).containsExactly(deletedAttribute.token)
    }

    @Test
    fun `excludes the attribute tokens of values whose source is not a brand tag`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        )
        val materialAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Material",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        )
        val patternAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Pattern",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        )
        val red = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Color", value = "Red")
        val cotton = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Material", value = "Cotton")
        val striped = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Pattern", value = "Striped")
        createBrandTaggedValue(product.token, brand.token, colorAttribute.token, red.token)
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = materialAttribute.token,
            taxonomyAttributeValueToken = cotton.token,
            source = GPT_TAG,
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = patternAttribute.token,
            taxonomyAttributeValueToken = striped.token,
            source = ADMIN_DELETE_TAG,
        )

        assertThat(getAttributeTokens(listOf(product.token))).containsExactly(colorAttribute.token)
    }

    @Test
    fun `excludes the attribute tokens of deleted values`() {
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

        assertThat(getAttributeTokens(listOf(product.token))).isEmpty()
    }

    @Test
    fun `returns the attribute tokens of values whose attribute row is missing`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        )
        val red = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Color", value = "Red")
        val missingAttributeToken = Token.generate<TAXONOMY_ATTRIBUTE>()
        createBrandTaggedValue(product.token, brand.token, colorAttribute.token, red.token)
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = missingAttributeToken,
            strValue = "Orphan",
        )

        assertThat(getAttributeTokens(listOf(product.token)))
            .containsExactlyInAnyOrder(colorAttribute.token, missingAttributeToken)
    }

    @Test
    fun `returns the attribute tokens of every requested product`() {
        val brand = testSetupHelper.createBrand()
        val colorProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val materialProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val otherProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val colorAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Color",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        )
        val materialAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Material",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        )
        val patternAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Pattern",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
        )
        val red = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Color", value = "Red")
        val cotton = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Material", value = "Cotton")
        val striped = testSetupHelper.createTaxonomyAttributeValue(attributeName = "Pattern", value = "Striped")
        createBrandTaggedValue(colorProduct.token, brand.token, colorAttribute.token, red.token)
        createBrandTaggedValue(materialProduct.token, brand.token, materialAttribute.token, cotton.token)
        createBrandTaggedValue(otherProduct.token, brand.token, patternAttribute.token, striped.token)

        assertThat(getAttributeTokens(listOf(colorProduct.token, materialProduct.token)))
            .containsExactlyInAnyOrder(colorAttribute.token, materialAttribute.token)
    }

    @Test
    fun `returns no attribute tokens when asked for no products`() {
        assertThat(getAttributeTokens(listOf())).isEmpty()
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

    private fun getAttributeTokens(productTokens: List<Token<PRODUCT>>): Set<Token<TAXONOMY_ATTRIBUTE>> {
        return transactor.callReplicaReadOnly { session ->
            TaxonomyQueries.getBrandTaggedTaxonomyAttributeTokens(session, productTokens)
        }
    }
}
