package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestSessionDataProvider
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.localization.LocaleKey
import com.faire.pdp.PdpSetting.HIDE_PDP_MATERIAL_METAFIELDS_WITH_MATERIALS_SECTION_261120
import com.faire.pdp.PdpSetting.MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.proto.data.BasicUser
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsResponse
import com.faire.proto.data.RetailerAssistantProduct.ProductAttribute
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.Action
import misk.inject.keyOf
import misk.scope.ActionScope
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.FakeHttpCall
import misk.web.HttpCall
import okhttp3.Headers
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.Optional
import javax.servlet.http.HttpServletRequest

@MiskTest(startService = true)
@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantProductMetafieldsTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var actionScope: ActionScope

    @Inject
    private lateinit var service: RetailerAssistantProductsAndBrandsService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `exposes metafields and applies material and measurement filters unconditionally even when PDP toggle is off`() {
        settingsMutator.writeSingleValue(HIDE_PDP_MATERIAL_METAFIELDS_WITH_MATERIALS_SECTION_261120, false)

        val brand = testSetupHelper.createBrand()
        val metafieldOnlyProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val filteredProduct = testSetupHelper.createProductForBrand(brandToken = brand.token, createProductOption = false)
        val measurementsOption = testSetupHelper.createProductOption(
            productToken = filteredProduct.token,
            brandToken = brand.token,
            optionName = "Default",
        )
        testSetupHelper.updateProductOption(measurementsOption.token) { event ->
            event.copy(
                version = event.version + 1,
                physicalMeasurements = Measurements(
                    massUnit = MassUnit.OUNCES,
                    weight = 8.0,
                    distanceUnit = DistanceUnit.INCHES,
                    width = 4.0,
                ),
            )
        }

        val material = testSetupHelper.createTaxonomyAttribute(
            name = "Material",
            uniqueAdminDisplayName = "home decor hard material",
            type = TaxonomyAttributeType.CONSTRAINED_STRING_MULTI,
            displayOnProductPage = false,
        )
        settingsMutator.writeSingleValue(MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS, listOf(material.slug))
        val ceramicValue = testSetupHelper.createTaxonomyAttributeValue(material.name, "Ceramic")
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = filteredProduct.token,
            brandToken = brand.token,
            taxonomyAttributeToken = material.token,
            taxonomyAttributeValueToken = ceramicValue.token,
        )

        testSetupHelper.createProductMetafield(metafieldOnlyProduct.token, name = "Material", value = "Stoneware")
        testSetupHelper.createProductMetafield(metafieldOnlyProduct.token, name = "Blank", value = "   ")
        testSetupHelper.createProductMetafield(metafieldOnlyProduct.token, name = "Deleted", value = "Old", deleted = true)

        testSetupHelper.createProductMetafield(filteredProduct.token, name = "Material", value = "Porcelain")
        testSetupHelper.createProductMetafield(filteredProduct.token, name = "Fabric", value = "Cotton")
        testSetupHelper.createProductMetafield(filteredProduct.token, name = "Item weight", value = "8 oz")
        testSetupHelper.createProductMetafield(filteredProduct.token, name = "Package width", value = "4 in")
        testSetupHelper.createProductMetafield(filteredProduct.token, name = "Scent", value = "Unscented")

        val response = fetch(productTokens = setOf(metafieldOnlyProduct.token, filteredProduct.token))

        assertThat(response.productsByToken.getValue(metafieldOnlyProduct.token.id).attributes).containsExactly(
            ProductAttribute(name = "Material", values = listOf("Stoneware")),
        )
        assertThat(response.productsByToken.getValue(filteredProduct.token.id).attributes).containsExactly(
            ProductAttribute(name = "Material", values = listOf("Ceramic")),
            ProductAttribute(name = "Scent", values = listOf("Unscented")),
        )
    }

    @Test
    fun `dedups metafields against unlocalized English BRAND_TAG names across English and non-English locales`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val care = testSetupHelper.createTaxonomyAttribute(
            name = "Care",
            type = TaxonomyAttributeType.TEXT,
            displayOnProductPage = true,
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = care.token,
            strValue = "Hand wash",
        )
        testSetupHelper.createTaxonomyAttributeLocalizedData(
            localeKey = LocaleKey.FRENCH,
            taxonomyAttributeToken = care.token,
            name = "Entretien",
        )
        testSetupHelper.createProductMetafield(product.token, name = " care ", value = "Machine wash")
        testSetupHelper.createProductMetafield(product.token, name = "Scent", value = "Lavender")

        val englishResponse = fetch(productTokens = setOf(product.token), localeKey = LocaleKey.ENGLISH)
        assertThat(englishResponse.productsByToken.getValue(product.token.id).attributes).containsExactly(
            ProductAttribute(name = "Care", values = listOf("Hand wash")),
            ProductAttribute(name = "Scent", values = listOf("Lavender")),
        )

        val frenchResponse = fetch(productTokens = setOf(product.token), localeKey = LocaleKey.FRENCH)
        assertThat(frenchResponse.productsByToken.getValue(product.token.id).attributes).containsExactly(
            ProductAttribute(name = "Entretien", values = listOf("Hand wash")),
            ProductAttribute(name = "Scent", values = listOf("Lavender")),
        )
    }

    private fun fetch(
        productTokens: Set<Token<PRODUCT>>,
        retailerToken: Token<RETAILER> = testSetupHelper.createRetailer().token,
        localeKey: LocaleKey = LocaleKey.ENGLISH,
    ): BatchFetchRetailerAssistantProductsAndBrandsResponse {
        val sessionData = sessionDataProvider.set(
            user = BasicUser(token = Token.generate<USER>().id, localeKey = localeKey.toProto()),
            retailerToken = retailerToken,
        )
        val seedData = mapOf(
            keyOf<HttpCall>() to FakeHttpCall(requestHeaders = Headers.Builder().build()),
            seedMapEntry(Optional.empty<Action>()),
            seedMapEntry(Optional.of(sessionData)),
            seedMapEntry(Optional.empty<HttpServletRequest>()),
        )
        return actionScope.create(seedData).inScope {
            service.batchFetch(
                request = BatchFetchRetailerAssistantProductsAndBrandsRequest(
                    productTokens = productTokens.map { it.id },
                    includeBrands = false,
                ),
                retailerToken = retailerToken,
            )
        }
    }
}
