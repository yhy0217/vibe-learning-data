package com.faire.layout.see_more

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.conductor.CoreConductorSetting.BUNDLED_FOI_BANNER_RP_PSLY_XP_261014
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames.SEE_MORE_POPULAR_WITH_STORES_LIKE_YOURS
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentByName
import com.faire.layout.getComponents
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.Component
import com.faire.proto.data.SeeMoreRecommenderType
import com.faire.retailerprofile.embeddings.PredictedEmbeddingRecord
import com.faire.retailerprofile.embeddings.RpPredictedGnnV2EmbeddingDynamoDataProvider
import com.faire.retailerprofile.shoppingintent.RetailerShoppingIntentC3Mapping
import com.faire.retailerprofile.shoppingintent.RetailerShoppingIntentC3MappingDynamoDataProvider
import com.faire.retailerprofile.shoppingintent.RetailerShoppingIntentC3PathIdentifier
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SEE_MORE_PAGE_MAX_TOKENS = 7
private const val PRODUCT_PAGE_CAROUSEL_NAME = "product_page_popular_with_stores_like_yours_rp"
private const val BRAND_PAGE_CAROUSEL_NAME = "brand_page_popular_with_stores_like_yours_rp"
private const val BRAND_PAGE_PRODUCT_COUNT = 15
private const val ENOUGH_PRODUCT_COUNT = 12

@TagProductArea(ProductArea.SEE_MORE_PAGE)
@MiskTest(startService = true)
internal class SeeMorePopularWithStoresLikeYoursSduiRecommenderIntegrationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var predictedEmbeddingProvider: RpPredictedGnnV2EmbeddingDynamoDataProvider

    @Inject
    private lateinit var c3MappingProvider: RetailerShoppingIntentC3MappingDynamoDataProvider

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929, false)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, false)
        settingsMutator.writeSingleValue(SDUI_SLATE_CAROUSEL_261006, false)
        retailerUser = retailerUserTesterFactory.create()
        faireDynamoDBClient.createTableForProvider(predictedEmbeddingProvider)
        faireDynamoDBClient.createTableForProvider(c3MappingProvider)
        predictedEmbeddingProvider.putItem(
            key = retailerUser.token.id,
            value = PredictedEmbeddingRecord(embedding = listOf(0.1f, 0.2f)),
        )
        c3MappingProvider.putItem(
            key = retailerUser.token,
            value = RetailerShoppingIntentC3Mapping(
                pathIdentifiers = listOf(
                    RetailerShoppingIntentC3PathIdentifier(pathIdentifier = "home", relevanceScore = 1.0),
                ),
                displayPaths = listOf(),
            ),
        )
    }

    @Test
    fun `treatment retailer gets a see-more grid made of the retrieved products`() {
        settingsMutator.writeSingleValue(BUNDLED_FOI_BANNER_RP_PSLY_XP_261014, true)
        val retrievedTokens = retrieveProducts(ENOUGH_PRODUCT_COUNT)

        val component = getSeeMoreComponents().single()

        assertThat(component.loggingData!!.componentName).isEqualTo(SEE_MORE_POPULAR_WITH_STORES_LIKE_YOURS)
        val tileTokens = component.gridComponent!!.tiles.map {
            it.productWithBrandInfoTile!!.product!!.product!!.token!!
        }
        assertThat(tileTokens).hasSize(SEE_MORE_PAGE_MAX_TOKENS)
        assertThat(tileTokens).doesNotHaveDuplicates()
        assertThat(tileTokens).isSubsetOf(retrievedTokens.map { it.id })
    }

    @Test
    fun `the product page carousel shop all button opens the see-more page for treatment retailers`() {
        settingsMutator.writeSingleValue(BUNDLED_FOI_BANNER_RP_PSLY_XP_261014, true)
        retrieveProducts(ENOUGH_PRODUCT_COUNT)
        val currentProduct = testSetupHelper.createProductForBrand(testSetupHelper.createBrand().token).token

        val carousel = retailerUser.getProductPageSDUIComponents(currentProduct)
            .getComponentByName(PRODUCT_PAGE_CAROUSEL_NAME)!!
            .carouselComponent!!

        assertShopAllOpensSeeMorePage(carousel)
    }

    @Test
    fun `the brand page carousel shop all button opens the see-more page for treatment retailers`() {
        settingsMutator.writeSingleValue(BUNDLED_FOI_BANNER_RP_PSLY_XP_261014, true)
        retrieveProducts(ENOUGH_PRODUCT_COUNT)
        val brand = testSetupHelper.createBrand().token
        repeat(BRAND_PAGE_PRODUCT_COUNT) { testSetupHelper.createProductForBrand(brand) }

        val carousel = retailerUser.getBrandPageSDUIComponents(brand)
            .getComponentByName(BRAND_PAGE_CAROUSEL_NAME)!!
            .carouselComponent!!

        assertShopAllOpensSeeMorePage(carousel)
    }

    private fun assertShopAllOpensSeeMorePage(carousel: CarouselComponent) {
        val button = carousel.ctaButton!!
        val link = button.onClick.single().navigate!!.link!!
        assertThat(button.text).isEqualTo("Shop all")
        assertThat(link).startsWith("/see-more")

        val seeMoreType = link.substringAfter("seeMoreType=").substringBefore("&")
        val component = retailerUser.getSeeMoreViewLayout(seeMoreType = seeMoreType).getComponents().single()

        assertThat(component.loggingData!!.componentName).isEqualTo(SEE_MORE_POPULAR_WITH_STORES_LIKE_YOURS)
    }

    private fun retrieveProducts(count: Int): List<Token<PRODUCT>> {
        val tokens = List(count) {
            testSetupHelper.createProductForBrand(testSetupHelper.createBrand().token).token
        }
        searchServiceClient.addRecommendedProducts(tokens)
        return tokens
    }

    private fun getSeeMoreComponents(): List<Component> = retailerUser.getSeeMoreViewLayout(
        seeMoreType = SeeMoreRecommenderType.POPULAR_WITH_STORES_LIKE_YOURS.value.toString(),
    ).getComponents()
}
