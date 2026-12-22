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
internal class LoggedOutHomepageGlobalProductsRecommenderTest : LoggedOutHomepageCarouselComponentTestBase() {
    @MiskTestModule
    private val module = LoggedOutHomepageCarouselTestModule

    @Inject
    private lateinit var recommender: LoggedOutHomepageGlobalProductsRecommender

    @Test
    fun `products are interleaved across categories following ORDERED_TOP_CATEGORY_PATHS order`() {
        val homeLivingProducts = List(3) { Token.generate<PRODUCT>() }
        val apparelProducts = List(2) { Token.generate<PRODUCT>() }
        val foodDrinkProducts = List(4) { Token.generate<PRODUCT>() }

        val keyToImages = mutableMapOf<Pair<String, Number>, TopSellingProductImage>()

        for ((index, product) in homeLivingProducts.withIndex()) {
            keyToImages[("GLOBAL+home_living" to index)] =
                TopSellingProductImage(product.id, "https://example.com/home$index.jpg")
        }

        for ((index, product) in apparelProducts.withIndex()) {
            keyToImages[("GLOBAL+apparel" to index)] =
                TopSellingProductImage(product.id, "https://example.com/apparel$index.jpg")
        }

        for ((index, product) in foodDrinkProducts.withIndex()) {
            keyToImages[("GLOBAL+food_drink" to index)] =
                TopSellingProductImage(product.id, "https://example.com/food$index.jpg")
        }

        withGlobalCarouselSession {
            seedDynamo(keyToImages)
            val productTokens = recommender.updateCarouselTokens()!!.productTokens()

            val expectedTokens = listOf(
                homeLivingProducts[0].id,
                apparelProducts[0].id,
                foodDrinkProducts[0].id,
                homeLivingProducts[1].id,
                apparelProducts[1].id,
                foodDrinkProducts[1].id,
                homeLivingProducts[2].id,
                foodDrinkProducts[2].id,
                foodDrinkProducts[3].id,
            )

            assertThat(productTokens).containsExactlyElementsOf(expectedTokens)
        }
    }

    @Test
    fun `removes duplicate product tokens when same product appears in multiple categories`() {
        val popularProduct = Token.generate<PRODUCT>()
        val otherProducts = List(6) { Token.generate<PRODUCT>() }

        val keyToImages = mutableMapOf<Pair<String, Number>, TopSellingProductImage>()

        keyToImages[("GLOBAL+home_living" to 0)] =
            TopSellingProductImage(popularProduct.id, "https://example.com/popular-home.jpg")
        keyToImages[("GLOBAL+apparel" to 0)] =
            TopSellingProductImage(popularProduct.id, "https://example.com/popular-apparel.jpg")

        for ((index, product) in otherProducts.withIndex()) {
            keyToImages[("GLOBAL+home_living" to (index + 1))] =
                TopSellingProductImage(product.id, "https://example.com/home$index.jpg")
        }

        withGlobalCarouselSession {
            seedDynamo(keyToImages)
            val productTokens = recommender.updateCarouselTokens()!!.productTokens()

            val popularProductCount = productTokens.count { it == popularProduct.id }

            assertThat(popularProductCount).isEqualTo(1)
        }
    }

    @Test
    fun `interleaving skips duplicates and moves to next product in category during interleaving`() {
        val sharedProduct1 = Token.generate<PRODUCT>()
        val sharedProduct2 = Token.generate<PRODUCT>()
        val homeLivingProduct1 = Token.generate<PRODUCT>()
        val homeLivingProduct2 = Token.generate<PRODUCT>()
        val apparelProduct1 = Token.generate<PRODUCT>()
        val apparelProduct2 = Token.generate<PRODUCT>()
        val foodProduct1 = Token.generate<PRODUCT>()

        val keyToImages = mutableMapOf<Pair<String, Number>, TopSellingProductImage>()

        keyToImages[("GLOBAL+home_living" to 0)] =
            TopSellingProductImage(sharedProduct1.id, "https://example.com/shared1-home.jpg")
        keyToImages[("GLOBAL+home_living" to 1)] =
            TopSellingProductImage(homeLivingProduct1.id, "https://example.com/home1.jpg")
        keyToImages[("GLOBAL+home_living" to 2)] =
            TopSellingProductImage(homeLivingProduct2.id, "https://example.com/home2.jpg")
        keyToImages[("GLOBAL+home_living" to 3)] =
            TopSellingProductImage(sharedProduct2.id, "https://example.com/shared2-home.jpg")

        keyToImages[("GLOBAL+apparel" to 0)] =
            TopSellingProductImage(sharedProduct1.id, "https://example.com/shared1-apparel.jpg")
        keyToImages[("GLOBAL+apparel" to 1)] =
            TopSellingProductImage(apparelProduct1.id, "https://example.com/apparel1.jpg")
        keyToImages[("GLOBAL+apparel" to 2)] =
            TopSellingProductImage(sharedProduct2.id, "https://example.com/shared2-apparel.jpg")
        keyToImages[("GLOBAL+apparel" to 3)] =
            TopSellingProductImage(apparelProduct2.id, "https://example.com/apparel2.jpg")

        keyToImages[("GLOBAL+food_drink" to 0)] =
            TopSellingProductImage(foodProduct1.id, "https://example.com/food1.jpg")
        keyToImages[("GLOBAL+food_drink" to 1)] =
            TopSellingProductImage(sharedProduct1.id, "https://example.com/shared1-food.jpg")
        keyToImages[("GLOBAL+food_drink" to 2)] =
            TopSellingProductImage(sharedProduct2.id, "https://example.com/shared2-food.jpg")

        withGlobalCarouselSession {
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
    fun `interleaving handles categories with different lengths and no duplicates`() {
        val homeLivingProducts = List(1) { Token.generate<PRODUCT>() }
        val apparelProducts = List(3) { Token.generate<PRODUCT>() }
        val foodDrinkProducts = List(2) { Token.generate<PRODUCT>() }

        val keyToImages = mutableMapOf<Pair<String, Number>, TopSellingProductImage>()

        for ((index, product) in homeLivingProducts.withIndex()) {
            keyToImages[("GLOBAL+home_living" to index)] =
                TopSellingProductImage(product.id, "https://example.com/home$index.jpg")
        }

        for ((index, product) in apparelProducts.withIndex()) {
            keyToImages[("GLOBAL+apparel" to index)] =
                TopSellingProductImage(product.id, "https://example.com/apparel$index.jpg")
        }

        for ((index, product) in foodDrinkProducts.withIndex()) {
            keyToImages[("GLOBAL+food_drink" to index)] =
                TopSellingProductImage(product.id, "https://example.com/food$index.jpg")
        }

        withGlobalCarouselSession {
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
}
