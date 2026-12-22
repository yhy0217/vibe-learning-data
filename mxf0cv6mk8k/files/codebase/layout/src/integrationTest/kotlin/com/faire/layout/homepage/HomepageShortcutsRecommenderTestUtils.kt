package com.faire.layout.homepage

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.mapToSet
import com.faire.core.time.TestClock
import com.faire.images.selectProductPrimaryImage
import com.faire.inference.pipeline.FakeInferencePipelineServiceClient
import com.faire.layout.OnClickEventNames.HOMEPAGE_SHORTCUTS_ON_CLICK_EVENT_NAME
import com.faire.layout.OnClickEventNames.HOMEPAGE_SHORTCUTS_ON_VIEW_EVENT_NAME
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Tile
import com.faire.proto.retailer.RetailerBrandInsight.InsightType
import com.faire.retailers.insights.RetailerBrandInsightContent.NewProductsContent
import com.faire.search.TestSearchServiceClient
import com.google.gson.Gson
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import java.util.concurrent.TimeUnit

internal class HomepageShortcutsRecommenderTestUtils @Inject constructor(
    private val testSetupHelper: TestSetupHelper,
    private val clock: TestClock,
    private val gson: Gson,
    private val searchServiceClient: TestSearchServiceClient,
    private val inferencePipelineServiceClient: FakeInferencePipelineServiceClient,
) {
    fun setUpInsightProducts(
        brandName: String,
        numOfProducts: Int = 5,
        retailer: RetailerUserTester,
        reuseExistingBrand: BrandEvent? = null,
        namesOfImages: List<String> = listOf("product"),
        advanceDays: Long = 3L,
    ): Pair<BrandEvent, List<ProductEvent>> {
        val testBrand = reuseExistingBrand ?: testSetupHelper.createBrand(name = brandName)
        val testProducts = List(numOfProducts) { i ->
            testSetupHelper.createProductForBrand(
                brandToken = testBrand.token,
                images = namesOfImages.mapIndexed { index, nameOfImage ->
                    Image(
                        token = Token.generate<IMAGE>().id,
                        url = "https://images.com/$nameOfImage.$i",
                        type = if (index == 0) {
                            Image.Type.HERO
                        } else {
                            Image.Type.PRODUCT
                        },
                    )
                },
            )
        }

        testSetupHelper.createRetailerBrandFollow(retailer.token, testBrand.token)

        testSetupHelper.createRetailerBrandInsight(
            brandToken = testBrand.token,
            retailerToken = retailer.token,
            type = InsightType.NEW_PRODUCTS,
            content = gson.toJson(NewProductsContent(productTokens = testProducts.mapToSet { it.token })),
        )

        clock.advance(advanceDays, TimeUnit.DAYS)

        return Pair(testBrand, testProducts)
    }

    fun setUpQuery(
        prefix: String,
        numOfProducts: Int = 5,
        filterKeys: List<String> = listOf(),
    ): List<Product> {
        val testBrand = testSetupHelper.createBrand()
        val testProducts = List(numOfProducts) { i ->
            testSetupHelper.createProductForBrand(
                brandToken = testBrand.token,
                name = "$prefix $i",
                images = listOf(
                    Image(
                        token = Token.generate<IMAGE>().id,
                        url = "https://images.com/product",
                        type = Image.Type.HERO,
                    ),
                ),
            )
        }

        searchServiceClient.overrideProductsForQuery(
            query = prefix,
            filterKeys = filterKeys,
            productTokens = testProducts.map { it.token },
        )
        return testProducts.map { product ->
            Product(
                token = product.token.id,
                images = listOf(Image(url = "https://images.com/product", type = Image.Type.HERO)),
            )
        }
    }

    fun overrideCustomSpellCheckSearches(spellingMistake: String, correctedSpelling: String) {
        searchServiceClient.overrideCustomSpellCheckSearches(spellingMistake, correctedSpelling)
    }

    fun setupBrandTestEmbeddings(brands: List<BrandEvent>) {
        val scoreMap = brands.reversed().mapIndexed { index, brand ->
            Pair(brand.token, 0.01 * index)
        }.toMap()
        inferencePipelineServiceClient.brandScores = { scoreMap }
    }
}

fun Tile.assertOnClickAndOnView(type: String, position: Int, text: String, query: String) {
    val logEvent = onView.single { it.logEvent?.eventName == HOMEPAGE_SHORTCUTS_ON_VIEW_EVENT_NAME }.logEvent!!
    assertThat(logEvent.existingNormalizedPath).isEqualTo(HOMEPAGE_SHORTCUTS_ON_VIEW_EVENT_NAME)
    assertThat(logEvent.sourceEventHash).isNotNull()
    assertThat(logEvent.parameters).isEqualTo(listOf(type, position.toString(), text))

    assertThat(onClick[0].navigate!!.link).startsWith(query)
    assertThat(onClick[1].logEvent!!.eventName).isEqualTo(HOMEPAGE_SHORTCUTS_ON_CLICK_EVENT_NAME)
    assertThat(onClick[1].logEvent!!.existingNormalizedPath).isEqualTo(HOMEPAGE_SHORTCUTS_ON_CLICK_EVENT_NAME)
    assertThat(onClick[1].logEvent!!.sourceEventHash).isNotNull()
    assertThat(onClick[1].logEvent!!.parameters).isEqualTo(
        listOf(type, position.toString(), text),
    )
}

fun Tile.assertSearchTile(
    typeOfSearch: String,
    index: Int,
    query: String,
    url: String,
    products: List<Product>,
    instanceIdentifier: String,
) {
    assertThat(loggingData!!.instanceIdentifier).isEqualTo(instanceIdentifier)
    assertThat(visualNavTile!!.subtitle).isNull()
    assertThat(visualNavTile!!.title).isEqualTo(query)
    assertThat(visualNavTile!!.firstImageUrl).isNotNull()
    assertThat(visualNavTile!!.secondImageUrl).isNotNull()
    assertThat(listOfNotNull(visualNavTile!!.firstImageUrl, visualNavTile!!.secondImageUrl)).containsExactlyInAnyOrderElementsOf(
        products.map { it.selectProductPrimaryImage()!!.url },
    )
    this.assertOnClickAndOnView(typeOfSearch, index, query, url)
}
