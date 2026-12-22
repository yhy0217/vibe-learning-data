package com.faire.layout.product_page

import com.faire.address.Country
import com.faire.catalogs.products.ProductEvent
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutSetting.MIGRATE_LOGGED_OUT_PDP_RELATED_PRODUCTS_261022
import com.faire.layout.OnClickEventNames.LOGGED_OUT_PDP_SIMILAR_PRODUCTS_CAROUSEL
import com.faire.layout.RecommenderMigrationParityTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.carouselTileTokens
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.AnonymousUserTester
import com.faire.localization.StringTranslator
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.ABOVE_TITLE
import com.faire.proto.data.LayoutElement.Type.PRODUCT_PAGE_HEADER_CAROUSEL
import com.faire.proto.data.ViewLayout
import com.faire.proto.logging.ProductSurfaceContainer.PRODUCT_PAGE_SIMILAR_PRODUCTS
import com.faire.search.TestSearchServiceClient
import com.faire.tasks.TestTaskRunner
import com.faire.test.DisableInjectorCache
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val COMPONENT_NAME = "web$LOGGED_OUT_PDP_SIMILAR_PRODUCTS_CAROUSEL"
private const val CAROUSEL_TITLE_STRING_KEY = "layout.api.product.similar-products-carousel.title"

@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = true)
@DisableInjectorCache
internal class LoggedOutProductPageRelatedProductsSduiMigrationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var parityTestUtils: RecommenderMigrationParityTestUtils

    @Inject
    private lateinit var stringTranslator: StringTranslator

    private lateinit var loggedOutUser: AnonymousUserTester
    private lateinit var product: ProductEvent
    private lateinit var recommendedProducts: List<ProductEvent>

    @BeforeEach
    fun setUp() {
        val brand = testSetupHelper.createBrand()
        product = testSetupHelper.createProductForBrand(brand.token)
        loggedOutUser = anonymousUserTesterFactory.create()
        recommendedProducts = List(5) { index ->
            val recommendedBrand = testSetupHelper.createBrand(
                basedInCountry = Country.USA,
                name = "Test Brand $index",
            )
            testSetupHelper.createProductForBrand(
                brandToken = recommendedBrand.token,
                name = "Test Product $index",
            )
        }
        searchServiceClient.addRecommendedProducts(recommendedProducts.map { it.token })
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `modernized recommender replaces the passthrough LayoutElement with a native SDUI carousel`() {
        val legacy = captureSduiPage(migrationEnabled = false)
        val modern = captureSduiPage(migrationEnabled = true)

        assertThat(legacy.component.carouselComponent).isNull()
        assertThat(legacy.component.layoutElement!!.type).isEqualTo(PRODUCT_PAGE_HEADER_CAROUSEL)

        with(modern.component) {
            assertThat(layoutElement).isNull()
            assertThat(carouselComponent!!.title?.text).isEqualTo(stringTranslator.get(CAROUSEL_TITLE_STRING_KEY))
            assertThat(carouselTileTokens()).containsExactlyElementsOf(recommendedProducts.map { it.token.id })
            assertThat(loggingData?.componentContainerDefinition?.productContainerDefinition?.productSurfaceContainer)
                .isEqualTo(PRODUCT_PAGE_SIMILAR_PRODUCTS)
        }
        assertThat(modern.siblingComponentNames).isEqualTo(legacy.siblingComponentNames)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `modernized recommender keeps serving the LayoutElement endpoint at parity`() {
        val elements = parityTestUtils.assertLegacyEndpointElementParity(
            migrationSetting = MIGRATE_LOGGED_OUT_PDP_RELATED_PRODUCTS_261022,
            componentName = COMPONENT_NAME,
            fetchLayoutElements = ::regenerateAndFetchLayoutElements,
        )

        with(elements.modernElement) {
            assertThat(type).isEqualTo(PRODUCT_PAGE_HEADER_CAROUSEL)
            assertThat(placement).isEqualTo(ABOVE_TITLE)
            assertThat(mainText).isEqualTo(stringTranslator.get(CAROUSEL_TITLE_STRING_KEY))
            assertThat(
                layoutElementData.map { it.leanProductWithBrandTile?.product?.product?.token },
            ).containsExactlyElementsOf(recommendedProducts.map { it.token.id })
        }
    }

    private fun captureSduiPage(
        migrationEnabled: Boolean,
    ): RecommenderMigrationParityTestUtils.MigrationArm = parityTestUtils.captureArm(
        migrationSetting = MIGRATE_LOGGED_OUT_PDP_RELATED_PRODUCTS_261022,
        enabled = migrationEnabled,
        componentName = COMPONENT_NAME,
        regenerateAndFetchPage = ::regenerateAndFetchSduiPage,
    )

    private fun regenerateAndFetchSduiPage(): ViewLayout {
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
        return loggedOutUser.getProductPageSDUIComponents(productToken = product.token)
    }

    private fun regenerateAndFetchLayoutElements(): List<LayoutElement> {
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
        return loggedOutUser.getProductPage(product.token).layoutElements
    }
}
