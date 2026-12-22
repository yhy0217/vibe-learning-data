package com.faire.layout.homepage

import com.faire.brands.BrandEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.images.selectPrimaryImage
import com.faire.inference.features.FakeStreamingFeatureStoreServiceClient
import com.faire.inference.pipeline.FakeInferencePipelineServiceClient
import com.faire.layout.OnClickEventNames.HOMEPAGE_SHORTCUTS
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentByName
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.inference.streaming.ProductForStreamingCartedProduct
import com.faire.proto.inference.streaming.StreamingCartedProduct
import com.faire.proto.rfc3339.Timestamp
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@MiskTest(startService = true)
internal class HomepageShortcutsCompleteTheCartTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var streamingFeatureStoreServiceClient: FakeStreamingFeatureStoreServiceClient

    @Inject
    private lateinit var homepageShortcutsRecommenderTestUtils: HomepageShortcutsRecommenderTestUtils

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var inferencePipelineServiceClient: FakeInferencePipelineServiceClient

    private lateinit var retailer: RetailerUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        retailer = retailerUserTesterFactory.create()

        // Create a brand and product
        brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        // Add product to cart via streaming feature store
        streamingFeatureStoreServiceClient.setCartedProducts(
            listOf(
                StreamingCartedProduct(
                    product = ProductForStreamingCartedProduct(
                        productToken = product.token.id,
                        taxonomyTypeToken = product.taxonomyTypeToken?.id,
                        isCheckedOut = false,
                    ),
                    timestamp = Timestamp(clock.currentTimeSeconds() - 50),
                ),
            ),
        )
    }

    @Test
    fun `complete the cart can be shown`() {
        testSetupHelper.refreshHomepageForRetailer(retailer.token)
        val completeTheCartTile = retailer.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles[0]

        assertThat(completeTheCartTile.visualNavTile!!.title).isEqualTo(brand.name)
        assertThat(completeTheCartTile.visualNavTile!!.subtitle).isEqualTo("Jump back in")
        completeTheCartTile.assertOnClickAndOnView(
            "COMPLETE_THE_SALE",
            1,
            brand.token.id,
            "/brand/${brand.token.id}",
        )
    }

    @Test
    fun `most recent brand added to cart with multiple products`() {
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val secondProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val olderProduct = testSetupHelper.createProductForBrand(brandToken = brand.token)

        // Add products to cart with different timestamps - newer product added later
        streamingFeatureStoreServiceClient.setCartedProducts(
            listOf(
                StreamingCartedProduct(
                    product = ProductForStreamingCartedProduct(
                        productToken = olderProduct.token.id,
                        taxonomyTypeToken = olderProduct.taxonomyTypeToken?.id,
                        isCheckedOut = false,
                        brandToken = brand.token.id,
                    ),
                    timestamp = Timestamp(clock.currentTimeSeconds() - 100), // older
                ),
                StreamingCartedProduct(
                    product = ProductForStreamingCartedProduct(
                        productToken = secondProduct.token.id,
                        taxonomyTypeToken = secondProduct.taxonomyTypeToken?.id,
                        isCheckedOut = false,
                        brandToken = brand.token.id,
                    ),
                    timestamp = Timestamp(clock.currentTimeSeconds() - 50),
                ),
                StreamingCartedProduct(
                    product = ProductForStreamingCartedProduct(
                        productToken = product.token.id,
                        taxonomyTypeToken = product.taxonomyTypeToken?.id,
                        isCheckedOut = false,
                        brandToken = brand.token.id,
                    ),
                    timestamp = Timestamp(clock.currentTimeSeconds() - 10), // newer but checked out
                ),
            ),
        )

        testSetupHelper.refreshHomepageForRetailer(retailer.token)
        val completeTheCartTile = retailer.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles[0]

        val productImages = listOf(product, secondProduct).map { it.images.selectPrimaryImage()!!.url }

        with(completeTheCartTile.visualNavTile!!) {
            assertThat(title).isEqualTo(brand.name)
            assertThat(subtitle).isEqualTo("Jump back in")
            assertThat(listOfNotNull(firstImageUrl, secondImageUrl)).containsExactlyElementsOf(productImages)
        }
    }

    @Test
    fun `most recent brand added to cart and not checked out shown`() {
        // Create two brands and products
        val olderBrand = testSetupHelper.createBrand(name = "Old")
        val checkedOutBrand = testSetupHelper.createBrand(name = "Checked out")
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        val olderProduct = testSetupHelper.createProductForBrand(brandToken = olderBrand.token)
        val checkedOutProduct = testSetupHelper.createProductForBrand(brandToken = checkedOutBrand.token)

        // Add products to cart with different timestamps - newer product added later
        streamingFeatureStoreServiceClient.setCartedProducts(
            listOf(
                StreamingCartedProduct(
                    product = ProductForStreamingCartedProduct(
                        productToken = olderProduct.token.id,
                        taxonomyTypeToken = olderProduct.taxonomyTypeToken?.id,
                        isCheckedOut = false,
                    ),
                    timestamp = Timestamp(clock.currentTimeSeconds() - 100), // older
                ),
                StreamingCartedProduct(
                    product = ProductForStreamingCartedProduct(
                        productToken = product.token.id,
                        taxonomyTypeToken = product.taxonomyTypeToken?.id,
                        isCheckedOut = false,
                    ),
                    timestamp = Timestamp(clock.currentTimeSeconds() - 50),
                ),
                StreamingCartedProduct(
                    product = ProductForStreamingCartedProduct(
                        productToken = checkedOutProduct.token.id,
                        taxonomyTypeToken = checkedOutProduct.taxonomyTypeToken?.id,
                        isCheckedOut = false,
                    ),
                    timestamp = Timestamp(clock.currentTimeSeconds() - 10), // newer but checked out
                ),
                StreamingCartedProduct(
                    product = ProductForStreamingCartedProduct(
                        productToken = checkedOutProduct.token.id,
                        taxonomyTypeToken = checkedOutProduct.taxonomyTypeToken?.id,
                        isCheckedOut = true,
                    ),
                    timestamp = Timestamp(clock.currentTimeSeconds()), // newer but checked out
                ),
            ),
        )

        testSetupHelper.refreshHomepageForRetailer(retailer.token)
        val completeTheCartTile = retailer.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles[0]

        assertThat(completeTheCartTile.visualNavTile!!.title).isEqualTo(brand.name)
        assertThat(completeTheCartTile.visualNavTile!!.subtitle).isEqualTo("Jump back in")
        completeTheCartTile.assertOnClickAndOnView(
            "COMPLETE_THE_SALE",
            1,
            brand.token.id,
            "/brand/${brand.token.id}",
        )
    }

    @Test
    fun `no duplicate shortcuts for the same brand when both brand insight and cart insight exist`() {
        // Create two brands and products for brand insights
        val (brand1, _) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(
            brandName = "Test Brand 1",
            retailer = retailer,
            numOfProducts = 1,
        )
        val (brand2, _) = homepageShortcutsRecommenderTestUtils.setUpInsightProducts(
            brandName = "Test Brand 2",
            retailer = retailer,
            numOfProducts = 1,
        )

        setupBrandTestEmbeddings(listOf(brand1, brand2))

        val product = testSetupHelper.createProductForBrand(brandToken = brand1.token)
        // Add product to cart for cart insights
        streamingFeatureStoreServiceClient.setCartedProducts(
            listOf(
                StreamingCartedProduct(
                    product = ProductForStreamingCartedProduct(
                        productToken = product.token.id,
                        taxonomyTypeToken = product.taxonomyTypeToken?.id,
                        isCheckedOut = false,
                        brandToken = brand1.token.id,
                    ),
                    timestamp = Timestamp(clock.currentTimeSeconds() - 50),
                ),
            ),
        )

        testSetupHelper.refreshHomepageForRetailer(retailer.token)
        val tiles = retailer.getHomepageSDUIViewLayout()
            .getComponentByName(HOMEPAGE_SHORTCUTS)!!
            .carouselComponent!!
            .tiles.filter { it.onClick[0].navigate!!.link!!.startsWith("/brand") }

        // Verify only one tile exists for the brand
        assertThat(tiles).hasSize(1)

        // Verify it's a brand insight tile (not a cart insight tile)
        val tile = tiles.single()
        assertThat(tile.visualNavTile!!.title).isEqualTo("Test Brand 1")
        assertThat(tile.visualNavTile!!.subtitle).isEqualTo("New products")
        tile.assertOnClickAndOnView(
            "BRAND_INSIGHT",
            2,
            brand1.token.id,
            "/brand/${brand1.token.id}?filters=category%3ANew%20Arrivals",
        )
    }

    private fun setupBrandTestEmbeddings(
        brands: List<BrandEvent>,
    ) {
        val scoreMap = brands.reversed().mapIndexed { index, brand ->
            Pair(brand.token, 0.01 * index)
        }.toMap()
        inferencePipelineServiceClient.brandScores = { scoreMap }
    }
}
