package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.pdp.information_sections.ProductInformationSectionsProvider
import com.faire.proto.data.Product
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSectionGroup
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.UserTranslatedString
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val ATTRIBUTE_TOKEN = Token.generate<TAXONOMY_ATTRIBUTE>()

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductInformationSectionGroupsProducerTest {
    private val actionScopedRequestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val productInformationSectionsProvider = mockk<ProductInformationSectionsProvider>()
    private val producer = ProductInformationSectionGroupsProducer(
        actionScopedRequestInformationProvider = actionScopedRequestInformationProvider,
        productInformationSectionsProvider = productInformationSectionsProvider,
    )

    private val sessionData = mockk<SessionData>(relaxed = true)
    private val taxonomyAttributes = mapOf(ATTRIBUTE_TOKEN to TaxonomyAttribute(token = ATTRIBUTE_TOKEN.id))

    private val productData = EnhancedProductProducer.EnhancedProductData(
        product = Product(token = "p_1"),
        capitalizedProductName = UserTranslatedString(original = "Name"),
        capitalizedProductDescription = UserTranslatedString(original = "Description"),
        madeIn = Country.ITA,
    )

    private val groups = listOf(ProductInformationSectionGroup(type = "DETAILS", title = "Details"))
    private val attributeValues = listOf(
        ProductTaxonomyAttributeValues(attribute = ProductTaxonomyAttribute(token = ATTRIBUTE_TOKEN.id)),
    )

    // The provider takes `product`, a description and two countries in a row, so a mis-mapped field would still
    // compile. Stubbing on exact arguments is what makes that fail: `capitalizedProductDescription` must land on
    // `userTranslatedProductDescription`, and `madeIn` on `madeInCountry` rather than on `retailerCountry`.
    @Test
    fun `produces the section groups the provider builds, mapping the enhanced product fields`() {
        stubNotMobileApp()
        stubProvider(isMobileApp = false)

        val result = producer.produces(
            productData = productData,
            attributeValues = attributeValues,
            retailerCountry = Country.FRA,
            sessionData = sessionData,
            taxonomyAttributes = taxonomyAttributes,
        )

        assertThat(result).isEqualTo(groups)
    }

    // isMobileApp gates the section line limits inside the provider, so it has to come from the request scope
    // rather than defaulting.
    @Test
    fun `passes isMobileApp through from the request scope`() {
        every { actionScopedRequestInformationProvider.getIfInScope() } returns
            mockk<RequestInformation> { every { isMobileApp } returns true }
        stubProvider(isMobileApp = true)

        val result = producer.produces(
            productData = productData,
            attributeValues = attributeValues,
            retailerCountry = Country.FRA,
            sessionData = sessionData,
            taxonomyAttributes = taxonomyAttributes,
        )

        assertThat(result).isEqualTo(groups)
    }

    private fun stubNotMobileApp() {
        every { actionScopedRequestInformationProvider.getIfInScope() } returns null
    }

    private fun stubProvider(isMobileApp: Boolean) {
        every {
            productInformationSectionsProvider.getProductInformationSectionGroups(
                product = productData.product.copy(attributeValues = attributeValues),
                userTranslatedProductDescription = productData.capitalizedProductDescription,
                madeInCountry = Country.ITA,
                retailerCountry = Country.FRA,
                isMobileApp = isMobileApp,
                sessionData = sessionData,
                taxonomyAttributes = taxonomyAttributes,
            )
        } returns groups
    }
}
