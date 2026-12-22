package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentByName
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.NOT_BOTTOM_CAROUSELS
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.Tile.ProductTileVariant.EVALUATE_TILE
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * End-to-end coverage for [BrandPageBuyFromSamplesSduiRecommender] running through the
 * brand-page compiler's producer-graph + non-LayoutElement pipeline.
 */
@TagProductArea(ProductArea.SAMPLES_RETAILER)
@MiskTest(startService = true)
internal class BrandPageBuyFromSamplesSduiRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand: Token<BRAND>
    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(SDUI_SLATE_CAROUSEL_261006, false)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, false)
        brand = testSetupHelper.createBrand().token
        retailer = retailerUserTesterFactory.create()

        val product = testSetupHelper.createProductForBrand(brand)
        val sampleRequest = testSetupHelper.createSampleRequest(brand, retailer.token)
        testSetupHelper.createSampleRequestProduct(sampleRequest.token, product.token)

        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `brand page SDUI carousel is served by BrandPageBuyFromSamplesSduiRecommender`() {
        val carousel = fetchCarousel()

        assertThat(carousel.title?.text)
            .isEqualTo("Products you recently sampled")
        assertThat(carousel.tiles).hasSize(1)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `carousel keeps legacy evaluate tiles without brand info when the renderable setting is off`() {
        val tile = fetchCarousel().tiles.single()

        assertThat(tile.renderableProductTile).isNull()
        assertThat(tile.productTile!!.variant).isEqualTo(EVALUATE_TILE)
        assertThat(tile.productTile!!.brandInfo).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `carousel emits renderable tiles without brand info when the evaluate renderable setting is on`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, true)

        val tile = fetchCarousel().tiles.single()

        assertThat(tile.productTile).isNull()
        assertThat(tile.productWithBrandInfoTile).isNull()
        assertThat(tile.renderableProductTile!!.layout).isNotNull()
        assertThat(tile.renderableProductTile!!.brandInfo).isNull()
    }

    private fun fetchCarousel(): CarouselComponent {
        return retailer
            .getBrandPageSDUIComponents(
                brandToken = brand,
                carouselsToReturn = NOT_BOTTOM_CAROUSELS,
            )
            .getComponentByName("brand_page_buy_from_samples")!!
            .carouselComponent!!
    }
}
