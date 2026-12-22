package com.faire.layout.actions

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.events.ImpressionTester
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929
import com.faire.product_tiles.ProductTileSetting.SHOW_ADS_LABEL_DISCLAIMER
import com.faire.proto.data.Component
import com.faire.proto.data.Product
import com.faire.proto.data.PromotedTypeList
import com.faire.proto.data.RpcProduct
import com.faire.proto.products.PromotedType
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val FIRST_AD_COMPONENT_INDEX = 2
private const val SECOND_AD_COMPONENT_INDEX = 7
private const val LEGAL_DISCLOSURE_TEXT_KEY = "ads.retailer_paid_placement_legal_disclaimer_eu_text"
private const val NUMBER_OF_TEST_PRODUCTS = 12

@MiskTest(startService = true)
@TagProductArea(ProductArea.ADS)
internal class AdsHomeFeedTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    private lateinit var retailerUserTester: RetailerUserTester

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var impressionTester: ImpressionTester

    private lateinit var testProductTokenList: List<Token<PRODUCT>>
    private lateinit var testBrandTokenList: List<Token<BRAND>>
    private lateinit var adProduct1Token: String
    private lateinit var adProduct2Token: String

    @BeforeEach
    fun beforeEach() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929, false)

        // Create a retailer with FCO enabled
        retailerUserTester = retailerUserTesterFactory.create(
            lastOrderAt = clock.currentDateTime(),
        )

        setUpTestProductsWithAds()
    }

    @Test
    fun `ads from search are shown at the same positions in the home feed response`() {
        val response = retailerUserTester.getHomepagePaginatedComponents(pageNumber = 1)
        val components = response.layoutComponents!!.components

        // Ads at positions 2 and 7 are preserved
        // components[2] is the ad
        with(components[FIRST_AD_COMPONENT_INDEX].tileWrapperComponent!!.tile!!.productTile!!.product!!.product!!) {
            assertThat(isPromoted).isTrue()
            assertThat(promotedBy).contains(PromotedType.ADS)
            assertThat(token).isEqualTo(adProduct1Token)
        }

        // components[7] is the ad
        with(components[SECOND_AD_COMPONENT_INDEX].tileWrapperComponent!!.tile!!.productTile!!.product!!.product!!) {
            assertThat(isPromoted).isTrue()
            assertThat(promotedBy).contains(PromotedType.ADS)
            assertThat(token).isEqualTo(adProduct2Token)
        }

        // Organic positions don't have ads metadata
        organicComponents(components)
            .mapNotNull { it.tileWrapperComponent?.tile?.productTile?.product?.product }
            .forEach { product ->
                assertThat(product.isPromoted ?: false).isFalse()
                assertThat(product.promotedBy).doesNotContain(PromotedType.ADS)
            }
    }

    @Test
    fun `ads from search include promoted listings legal disclosure when setting is enabled`() {
        settingsMutator.writeSingleValue(SHOW_ADS_LABEL_DISCLAIMER, true)

        val response = retailerUserTester.getHomepagePaginatedComponents(pageNumber = 1)
        val components = response.layoutComponents!!.components
        val expectedDisclosure = stringTranslator.get(LEGAL_DISCLOSURE_TEXT_KEY)

        assertPromotedListingsLegalDisclosure(
            component = components[FIRST_AD_COMPONENT_INDEX],
            expectedDisclosure = expectedDisclosure,
        )
        assertPromotedListingsLegalDisclosure(
            component = components[SECOND_AD_COMPONENT_INDEX],
            expectedDisclosure = expectedDisclosure,
        )
        organicComponents(components)
            .forEach { component ->
                assertPromotedListingsLegalDisclosure(
                    component = component,
                    expectedDisclosure = null,
                )
            }
    }

    @Test
    fun `renderable tiles keep the ads promotion metadata that product impressions are derived from`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929, true)

        val response = retailerUserTester.getHomepagePaginatedComponents(pageNumber = 1)
        val components = response.layoutComponents!!.components

        with(renderableTile(components[FIRST_AD_COMPONENT_INDEX]).metadata!!) {
            assertThat(productToken).isEqualTo(adProduct1Token)
            assertThat(loggingMetadata!!.promotedBy).contains(PromotedType.ADS)
        }
        with(renderableTile(components[SECOND_AD_COMPONENT_INDEX]).metadata!!) {
            assertThat(productToken).isEqualTo(adProduct2Token)
            assertThat(loggingMetadata!!.promotedBy).contains(PromotedType.ADS)
        }
        val organicComponents = organicComponents(components)
        assertThat(organicComponents).isNotEmpty()
        assertThat(organicComponents).allSatisfy { component ->
            assertThat(renderableTile(component).metadata!!.loggingMetadata!!.promotedBy)
                .doesNotContain(PromotedType.ADS)
        }

        val adTokens = listOf(adProduct1Token, adProduct2Token)
        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions.filter { it.productToken in adTokens }).hasSize(adTokens.size)
        assertThat(productImpressions).allSatisfy { impression ->
            if (impression.productToken in adTokens) {
                assertThat(impression.promotedBy).contains(Product.PromotedType.ADS)
            } else {
                assertThat(impression.promotedBy).doesNotContain(Product.PromotedType.ADS)
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `renderable tiles carry an ad disclaimer for ads only, with the legal disclosure when enabled`(
        isLegalDisclosureEnabled: Boolean,
    ) {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929, true)
        settingsMutator.writeSingleValue(SHOW_ADS_LABEL_DISCLAIMER, isLegalDisclosureEnabled)

        val response = retailerUserTester.getHomepagePaginatedComponents(pageNumber = 1)
        val components = response.layoutComponents!!.components

        val expectedDisclosure = stringTranslator.get(LEGAL_DISCLOSURE_TEXT_KEY)
            .takeIf { isLegalDisclosureEnabled }
        listOf(FIRST_AD_COMPONENT_INDEX, SECOND_AD_COMPONENT_INDEX).forEach { index ->
            with(renderableTile(components[index]).adDisclaimer!!) {
                assertThat(labelText).isNull()
                assertThat(disclaimerText).isEqualTo(expectedDisclosure)
            }
        }
        val organicComponents = organicComponents(components)
        assertThat(organicComponents).isNotEmpty()
        assertThat(organicComponents).allSatisfy { component ->
            assertThat(renderableTile(component).adDisclaimer).isNull()
        }
    }

    private fun assertPromotedListingsLegalDisclosure(
        component: Component,
        expectedDisclosure: String?,
    ) {
        assertThat(
            component.tileWrapperComponent!!.tile!!.productTile!!.product!!.product!!.promotedListingsLegalDisclosure,
        ).isEqualTo(expectedDisclosure)
    }

    private fun organicComponents(components: List<Component>): List<Component> {
        return components.filterIndexed { index, _ ->
            index !in listOf(FIRST_AD_COMPONENT_INDEX, SECOND_AD_COMPONENT_INDEX)
        }
    }

    private fun renderableTile(component: Component): RenderableProductTile {
        return component.tileWrapperComponent!!.tile!!.renderableProductTile!!
    }

    private fun setUpTestProductsWithAds() {
        // Create 12 products in the database
        val testProducts = List(NUMBER_OF_TEST_PRODUCTS) {
            val testBrand = testSetupHelper.createBrand(basedInCountry = Country.USA)
            testSetupHelper.createProductForBrand(
                brandToken = testBrand.token,
            )
        }
        testProductTokenList = testProducts.map { it.token }
        testBrandTokenList = testProducts.map { it.brandToken }

        // Configure mock search with 10 organic products + 2 ads at positions 2 and 7
        val rpcProducts = testProductTokenList.mapIndexed { index, token ->
            when (index) {
                FIRST_AD_COMPONENT_INDEX -> {
                    adProduct1Token = token.id
                    RpcProduct(
                        token = token.id,
                        isPromoted = true,
                        promotedTypeList = PromotedTypeList(promotedTypes = listOf(PromotedType.ADS)),
                        productCandidateId = "ppi_ad_impression_$token",
                    )
                }
                SECOND_AD_COMPONENT_INDEX -> {
                    adProduct2Token = token.id
                    RpcProduct(
                        token = token.id,
                        isPromoted = true,
                        promotedTypeList = PromotedTypeList(promotedTypes = listOf(PromotedType.ADS)),
                        productCandidateId = "ppi_ad_impression_$token",
                    )
                }
                else -> {
                    RpcProduct(
                        token = token.id,
                        productCandidateId = "id_$token",
                    )
                }
            }
        }
        searchServiceClient.addRecommendedRpcProducts(rpcProducts)
    }
}
