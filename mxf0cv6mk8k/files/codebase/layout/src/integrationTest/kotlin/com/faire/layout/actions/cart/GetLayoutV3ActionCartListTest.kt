package com.faire.layout.actions.cart

import com.faire.api.isUnauthorized
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.layout.CartRecommendationSetting.CART_LIST_RECOMMENDATIONS_API_ENABLED_260831
import com.faire.layout.OnClickEventNames.CART_PAGE_PRODUCTS_YOU_MAY_LIKE
import com.faire.layout.OnClickEventNames.CART_PAGE_RECENTLY_VISITED_PRODUCTS
import com.faire.layout.ProductsYouMayLikeHelper.Companion.MIN_SIMILAR_PRODUCTS
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.carouselProductTokens
import com.faire.layout.getComponentByName
import com.faire.layout.getComponentsByName
import com.faire.layout.server_driven_ui_page_composers.renderedComponents
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.BrandUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.ViewLayout
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
internal class GetLayoutV3ActionCartListTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory
    @Inject private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory
    @Inject private lateinit var brandUserTesterFactory: BrandUserTester.Factory
    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var searchServiceClient: TestSearchServiceClient
    @Inject private lateinit var settingsMutator: SettingsMutator
    @Inject private lateinit var clock: TestClock
    @Inject private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var retailer: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailer = retailerUserTesterFactory.create()

        val visitedProducts = (1..5).map { testSetupHelper.createProductForBrand(testSetupHelper.createBrand().token) }
        testSetupHelper.createRetailerProductsVisitData(
            retailerToken = retailer.token,
            productTokens = visitedProducts.map { it.token },
            lastPerformedAt = clock.currentDateTime(),
        )

        val similarProducts = (1..(MIN_SIMILAR_PRODUCTS + 1)).map {
            testSetupHelper.createProductForBrand(testSetupHelper.createBrand().token)
        }
        searchServiceClient.addSimilarProductsWithMultimodalImageKNN(similarProducts.map { it.token })
    }

    @Test
    fun `serves the cart-list recommendation carousels`() {
        val viewLayout = retailer.getCartList()

        with(viewLayout) {
            assertThat(getComponentsByName(CART_PAGE_RECENTLY_VISITED_PRODUCTS)).hasSize(1)
            assertThat(getComponentsByName(CART_PAGE_PRODUCTS_YOU_MAY_LIKE)).hasSize(1)
        }
    }

    @Test
    fun `places products you may like before recently viewed on web`() {
        val viewLayout = actionScopedRequestInformationProvider.asWebBrowser { retailer.getCartList() }

        assertThat(viewLayout.cartCarouselNamesInOrder()).containsExactly(
            CART_PAGE_PRODUCTS_YOU_MAY_LIKE,
            CART_PAGE_RECENTLY_VISITED_PRODUCTS,
        )
    }

    @Test
    fun `places recently viewed before products you may like on the app`() {
        val viewLayout = actionScopedRequestInformationProvider.asMobileClient { retailer.getCartList() }

        assertThat(viewLayout.cartCarouselNamesInOrder()).containsExactly(
            CART_PAGE_RECENTLY_VISITED_PRODUCTS,
            CART_PAGE_PRODUCTS_YOU_MAY_LIKE,
        )
    }

    @Test
    fun `scopes the recently viewed carousel to the session's retailer`() {
        val otherRetailer = retailerUserTesterFactory.create()
        val otherVisitedProducts = (1..5).map {
            testSetupHelper.createProductForBrand(testSetupHelper.createBrand().token)
        }
        testSetupHelper.createRetailerProductsVisitData(
            retailerToken = otherRetailer.token,
            productTokens = otherVisitedProducts.map { it.token },
            lastPerformedAt = clock.currentDateTime(),
        )

        val viewLayout = otherRetailer.getCartList()

        val carousel = viewLayout.getComponentByName(CART_PAGE_RECENTLY_VISITED_PRODUCTS)!!
        assertThat(carousel.carouselProductTokens())
            .containsExactlyInAnyOrderElementsOf(otherVisitedProducts.map { it.token.id })
    }

    @Test
    fun `rejects unauthenticated callers`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()

        assertThatThrownBy {
            anonymousUserTester.getCartList()
        }.isUnauthorized()
    }

    @Test
    fun `rejects brand users`() {
        val brandUserTester = brandUserTesterFactory.create(testSetupHelper.createBrand().token)

        assertThatThrownBy {
            brandUserTester.getCartList()
        }.isUnauthorized()
    }

    @Test
    fun `returns empty ViewLayout when the API killswitch is disabled`() {
        settingsMutator.writeSingleValue(CART_LIST_RECOMMENDATIONS_API_ENABLED_260831, false)

        val viewLayout = retailer.getCartList()

        assertThat(viewLayout).isEqualTo(ViewLayout())
    }

    private fun ViewLayout.cartCarouselNamesInOrder(): List<String> {
        return renderedComponents()
            .mapNotNull { it.loggingData?.componentName }
            .filter { it == CART_PAGE_PRODUCTS_YOU_MAY_LIKE || it == CART_PAGE_RECENTLY_VISITED_PRODUCTS }
    }
}
