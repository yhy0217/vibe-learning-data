package com.faire.layout.homepage.logged_out

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.SEO)
internal class LoggedOutHomepageGeoProductsRecommenderTest : LoggedOutHomepageCarouselComponentTestBase() {
    @MiskTestModule
    private val module = LoggedOutHomepageCarouselTestModule

    @Inject
    private lateinit var recommender: LoggedOutHomepageGeoProductsRecommender

    @Test
    fun `products are ordered by geo specificity then interleaved`() {
        val homeLivingProducts = List(3) { Token.generate<PRODUCT>() }
        val apparelProducts = List(3) { Token.generate<PRODUCT>() }

        val keyToImages = mutableMapOf<Pair<String, Number>, TopSellingProductImage>()

        keyToImages[("NA|CAN|ON+home_living" to 0)] =
            TopSellingProductImage(homeLivingProducts[0].id, "https://example.com/home-state.jpg")
        keyToImages[("NA|CAN+home_living" to 0)] =
            TopSellingProductImage(homeLivingProducts[1].id, "https://example.com/home-country.jpg")
        keyToImages[("NA|CAN+home_living" to 1)] =
            TopSellingProductImage(homeLivingProducts[2].id, "https://example.com/home-country.jpg")

        keyToImages[("NA|CAN|ON+apparel" to 0)] =
            TopSellingProductImage(apparelProducts[0].id, "https://example.com/apparel-state.jpg")
        keyToImages[("NA|CAN+apparel" to 0)] =
            TopSellingProductImage(apparelProducts[1].id, "https://example.com/apparel-country.jpg")
        keyToImages[("NA|CAN+apparel" to 1)] =
            TopSellingProductImage(apparelProducts[2].id, "https://example.com/apparel-country.jpg")

        withGeoCarouselSession {
            seedDynamo(keyToImages)
            val productTokens = recommender.updateCarouselTokens()!!.productTokens()

            val expectedTokens = listOf(
                homeLivingProducts[0].id,
                apparelProducts[0].id,
                homeLivingProducts[1].id,
                apparelProducts[1].id,
                homeLivingProducts[2].id,
                apparelProducts[2].id,
            )

            assertThat(productTokens).containsExactlyElementsOf(expectedTokens)
        }
    }

    @Test
    fun `removes duplicate product tokens when same product appears`() {
        val popularProduct = Token.generate<PRODUCT>()
        val otherProducts = List(5) { Token.generate<PRODUCT>() }

        val keyToImages = mutableMapOf<Pair<String, Number>, TopSellingProductImage>()

        keyToImages[("NA|CAN|ON+home_living" to 0)] =
            TopSellingProductImage(popularProduct.id, "https://example.com/popular-state.jpg")
        keyToImages[("NA|CAN+home_living" to 0)] =
            TopSellingProductImage(popularProduct.id, "https://example.com/popular-country.jpg")
        keyToImages[("GLOBAL+home_living" to 0)] =
            TopSellingProductImage(popularProduct.id, "https://example.com/popular-global.jpg")

        for ((index, product) in otherProducts.withIndex()) {
            keyToImages[("NA+home_living" to index)] =
                TopSellingProductImage(product.id, "https://example.com/other$index.jpg")
        }

        withGeoCarouselSession {
            seedDynamo(keyToImages)
            val productTokens = recommender.updateCarouselTokens()!!.productTokens()

            val expectedTokens = listOf(popularProduct.id) + otherProducts.map { it.id }

            assertThat(productTokens).isEqualTo(expectedTokens)
        }
    }

    @Test
    fun `interleaving skips duplicates`() {
        val sharedProduct1 = Token.generate<PRODUCT>()
        val sharedProduct2 = Token.generate<PRODUCT>()
        val homeLivingProduct1 = Token.generate<PRODUCT>()
        val homeLivingProduct2 = Token.generate<PRODUCT>()
        val apparelProduct1 = Token.generate<PRODUCT>()
        val apparelProduct2 = Token.generate<PRODUCT>()
        val foodProduct1 = Token.generate<PRODUCT>()

        val keyToImages = mutableMapOf<Pair<String, Number>, TopSellingProductImage>()

        keyToImages[("NA|CAN|ON+home_living" to 0)] =
            TopSellingProductImage(sharedProduct1.id, "https://example.com/shared1-home-state.jpg")
        keyToImages[("NA|CAN+home_living" to 0)] =
            TopSellingProductImage(homeLivingProduct1.id, "https://example.com/home1-country.jpg")
        keyToImages[("NA|CAN+home_living" to 1)] =
            TopSellingProductImage(homeLivingProduct2.id, "https://example.com/home2-country.jpg")
        keyToImages[("NA+home_living" to 0)] =
            TopSellingProductImage(sharedProduct2.id, "https://example.com/shared2-home-continent.jpg")

        keyToImages[("NA|CAN|ON+apparel" to 0)] =
            TopSellingProductImage(sharedProduct1.id, "https://example.com/shared1-apparel-state.jpg")
        keyToImages[("NA|CAN+apparel" to 0)] =
            TopSellingProductImage(apparelProduct1.id, "https://example.com/apparel1-country.jpg")
        keyToImages[("NA+apparel" to 0)] =
            TopSellingProductImage(sharedProduct2.id, "https://example.com/shared2-apparel-continent.jpg")
        keyToImages[("NA+apparel" to 1)] =
            TopSellingProductImage(apparelProduct2.id, "https://example.com/apparel2-continent.jpg")

        keyToImages[("NA|CAN|ON+food_drink" to 0)] =
            TopSellingProductImage(foodProduct1.id, "https://example.com/food1-state.jpg")
        keyToImages[("NA|CAN+food_drink" to 0)] =
            TopSellingProductImage(sharedProduct1.id, "https://example.com/shared1-food-country.jpg")
        keyToImages[("NA+food_drink" to 0)] =
            TopSellingProductImage(sharedProduct2.id, "https://example.com/shared2-food-continent.jpg")

        withGeoCarouselSession {
            seedDynamo(keyToImages)
            val productTokens = recommender.updateCarouselTokens()!!.productTokens()

            val expectedTokens = listOf(
                sharedProduct1.id,
                apparelProduct1.id,
                foodProduct1.id,
                homeLivingProduct1.id,
                sharedProduct2.id,
                homeLivingProduct2.id,
                apparelProduct2.id,
            )

            assertThat(productTokens).containsExactlyElementsOf(expectedTokens)
        }
    }

    @Test
    fun `interleaving handles categories with different lengths`() {
        val homeLivingProducts = List(1) { Token.generate<PRODUCT>() }
        val apparelProducts = List(3) { Token.generate<PRODUCT>() }
        val foodDrinkProducts = List(2) { Token.generate<PRODUCT>() }

        val keyToImages = mutableMapOf<Pair<String, Number>, TopSellingProductImage>()

        for ((index, product) in homeLivingProducts.withIndex()) {
            keyToImages[("NA|CAN|ON+home_living" to index)] =
                TopSellingProductImage(product.id, "https://example.com/home$index.jpg")
        }

        for ((index, product) in apparelProducts.withIndex()) {
            keyToImages[("NA|CAN|ON+apparel" to index)] =
                TopSellingProductImage(product.id, "https://example.com/apparel$index.jpg")
        }

        for ((index, product) in foodDrinkProducts.withIndex()) {
            keyToImages[("NA|CAN|ON+food_drink" to index)] =
                TopSellingProductImage(product.id, "https://example.com/food$index.jpg")
        }

        withGeoCarouselSession {
            seedDynamo(keyToImages)
            val productTokens = recommender.updateCarouselTokens()!!.productTokens()

            val expectedTokens = listOf(
                homeLivingProducts[0].id,
                apparelProducts[0].id,
                foodDrinkProducts[0].id,
                apparelProducts[1].id,
                foodDrinkProducts[1].id,
                apparelProducts[2].id,
            )

            assertThat(productTokens).containsExactlyElementsOf(expectedTokens)
        }
    }

    @Test
    fun `global products are included after geo-specific products`() {
        val stateProducts = List(2) { Token.generate<PRODUCT>() }
        val countryProducts = List(2) { Token.generate<PRODUCT>() }
        val continentProducts = List(2) { Token.generate<PRODUCT>() }
        val globalProducts = List(2) { Token.generate<PRODUCT>() }

        val keyToImages = mutableMapOf<Pair<String, Number>, TopSellingProductImage>()

        for ((index, product) in stateProducts.withIndex()) {
            keyToImages[("NA|CAN|ON+home_living" to index)] =
                TopSellingProductImage(product.id, "https://example.com/state$index.jpg")
        }

        for ((index, product) in countryProducts.withIndex()) {
            keyToImages[("NA|CAN+home_living" to index)] =
                TopSellingProductImage(product.id, "https://example.com/country$index.jpg")
        }

        for ((index, product) in continentProducts.withIndex()) {
            keyToImages[("NA+home_living" to index)] =
                TopSellingProductImage(product.id, "https://example.com/continent$index.jpg")
        }

        for ((index, product) in globalProducts.withIndex()) {
            keyToImages[("GLOBAL+home_living" to index)] =
                TopSellingProductImage(product.id, "https://example.com/global$index.jpg")
        }

        withGeoCarouselSession {
            seedDynamo(keyToImages)
            val productTokens = recommender.updateCarouselTokens()!!.productTokens()

            val expectedTokens = stateProducts.map { it.id } +
                countryProducts.map { it.id } +
                continentProducts.map { it.id } +
                globalProducts.map { it.id }
            assertThat(productTokens).containsExactlyElementsOf(expectedTokens)
        }
    }

    @Test
    fun `falls back to global products when no geo-specific products available`() {
        val globalHomeLivingProducts = List(3) { Token.generate<PRODUCT>() }
        val globalApparelProducts = List(3) { Token.generate<PRODUCT>() }

        val keyToImages = mutableMapOf<Pair<String, Number>, TopSellingProductImage>()

        for ((index, product) in globalHomeLivingProducts.withIndex()) {
            keyToImages[("GLOBAL+home_living" to index)] =
                TopSellingProductImage(product.id, "https://example.com/global-home$index.jpg")
        }

        for ((index, product) in globalApparelProducts.withIndex()) {
            keyToImages[("GLOBAL+apparel" to index)] =
                TopSellingProductImage(product.id, "https://example.com/global-apparel$index.jpg")
        }

        withGeoCarouselSession {
            seedDynamo(keyToImages)
            val productTokens = recommender.updateCarouselTokens()!!.productTokens()

            val expectedTokens = listOf(
                globalHomeLivingProducts[0].id,
                globalApparelProducts[0].id,
                globalHomeLivingProducts[1].id,
                globalApparelProducts[1].id,
                globalHomeLivingProducts[2].id,
                globalApparelProducts[2].id,
            )

            assertThat(productTokens).containsExactlyElementsOf(expectedTokens)
        }
    }

    @Test
    fun `global and geo products are interleaved across categories`() {
        val stateHomeLivingProduct = Token.generate<PRODUCT>()
        val globalHomeLivingProducts = List(2) { Token.generate<PRODUCT>() }
        val globalApparelProducts = List(3) { Token.generate<PRODUCT>() }

        val keyToImages = mutableMapOf<Pair<String, Number>, TopSellingProductImage>()

        keyToImages[("NA|CAN|ON+home_living" to 0)] =
            TopSellingProductImage(stateHomeLivingProduct.id, "https://example.com/state-home.jpg")

        for ((index, product) in globalHomeLivingProducts.withIndex()) {
            keyToImages[("GLOBAL+home_living" to index)] =
                TopSellingProductImage(product.id, "https://example.com/global-home$index.jpg")
        }

        for ((index, product) in globalApparelProducts.withIndex()) {
            keyToImages[("GLOBAL+apparel" to index)] =
                TopSellingProductImage(product.id, "https://example.com/global-apparel$index.jpg")
        }

        withGeoCarouselSession {
            seedDynamo(keyToImages)
            val productTokens = recommender.updateCarouselTokens()!!.productTokens()

            val expectedTokens = listOf(
                stateHomeLivingProduct.id,
                globalApparelProducts[0].id,
                globalHomeLivingProducts[0].id,
                globalApparelProducts[1].id,
                globalHomeLivingProducts[1].id,
                globalApparelProducts[2].id,
            )

            assertThat(productTokens).containsExactlyElementsOf(expectedTokens)
        }
    }
}
