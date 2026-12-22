package com.faire.layout.product_page

import com.faire.address.Country
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.useragent.UserAgent
import com.faire.layout.OnClickEventNames.LOGGED_OUT_PDP_SIMILAR_PRODUCTS_CAROUSEL
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.AnonymousUserTester
import com.faire.localization.StringTranslator
import com.faire.proto.data.LayoutElement.Placement.ABOVE_TITLE
import com.faire.proto.data.LayoutElement.Type.PRODUCT_PAGE_HEADER_CAROUSEL
import com.faire.proto.data.ProductPageLayoutResponse
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val ROBOT_USER_AGENT = UserAgent.from("GoogleBot")

@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = true)
internal class LoggedOutProductPageRelatedProductsRecommenderTest {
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
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var stringTranslator: StringTranslator

    private lateinit var loggedOutUser: AnonymousUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent

    @BeforeEach
    fun setup() {
        brand = testSetupHelper.createBrand()
        product = testSetupHelper.createProductForBrand(brand.token)
        loggedOutUser = anonymousUserTesterFactory.create()
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `logged out user carousel returns products`() {
        val recommendedProducts = setupProducts(5)
        searchServiceClient.addRecommendedProducts(recommendedProducts.map { it.token })

        val response = loggedOutUser.getProductPage(product.token)

        val layoutElement = response.layoutElements.single()
        with(layoutElement) {
            assertThat(mainText).isEqualTo(stringTranslator.get("layout.api.product.similar-products-carousel.title"))
            assertThat(type).isEqualTo(PRODUCT_PAGE_HEADER_CAROUSEL)
            assertThat(placement).isEqualTo(ABOVE_TITLE)
            assertThat(onClickEventName).isEqualTo("web$LOGGED_OUT_PDP_SIMILAR_PRODUCTS_CAROUSEL")
            assertThat(
                layoutElementData.map { it.leanProductWithBrandTile?.product?.product?.token },
            ).containsExactlyElementsOf(
                recommendedProducts.map { it.token.id },
            )
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `logged out user carousel returns no element when there are no products`() {
        val response = loggedOutUser.getProductPage(product.token)

        assertThat(response.layoutElements).isEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `robot user carousel returns products`() {
        val recommendedProducts = setupProducts(5)
        searchServiceClient.addRecommendedProducts(recommendedProducts.map { it.token })

        val response = asRobotUser {
            loggedOutUser.getProductPage(product.token)
        }

        assertThat(response.layoutElements).hasSize(1)
    }

    private fun asRobotUser(block: () -> ProductPageLayoutResponse): ProductPageLayoutResponse =
        loggedOutUser.withRequestInformationOverride(
            userAgent = ROBOT_USER_AGENT,
            block = block,
        )

    private fun setupProducts(count: Int): List<ProductEvent> {
        return List(count) { index ->
            val testBrand = testSetupHelper.createBrand(basedInCountry = Country.USA, name = "Test Brand $index")
            testSetupHelper.createProductForBrand(
                brandToken = testBrand.token,
                name = "Test Product $index",
            )
        }
    }
}
