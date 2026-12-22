package com.faire.seo

import com.faire.category.CategoryNames
import com.faire.category.CategoryTree
import com.faire.category.navigation.NavigationTreeService
import com.faire.common.RetailerToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.requests.QueryParameters
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionDataProvider
import com.faire.home.seo.CategoryPageUrlData
import com.faire.localization.LocaleKey
import com.faire.proto.data.Category
import com.faire.settings.Settings
import com.faire.settings.TaxonomySetting.ENABLE_LOGGED_IN_CATEGORY_REDIRECTS_260623
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEO)
internal class CategoryRedirectCheckerTest {
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val navigationTree = mockk<CategoryTree>(relaxed = true)
    private val navigationTreeService = mockk<NavigationTreeService>()
    private val retailerTokenProvider = mockk<ActionScopedOptional<RetailerToken>>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val settings = mockk<Settings>()

    private lateinit var checker: CategoryRedirectChecker

    @BeforeEach
    fun setUp() {
        checker = CategoryRedirectChecker(
            actionScopedRequestInformation = actionScopedRequestInformation,
            navigationTreeService = navigationTreeService,
            retailerTokenProvider = retailerTokenProvider,
            sessionDataProvider = sessionDataProvider,
            settings = settings,
        )
        every { actionScopedRequestInformation.getIfInScope() } returns null
        every { retailerTokenProvider.getIfInScope() } returns null
        every { sessionDataProvider.get() } returns null
        every { navigationTreeService.getTree(retailerToken = null, localeKey = LocaleKey.ENGLISH) } returns navigationTree
        every { navigationTree.categories } returns listOf()
        every { settings.get(ENABLE_LOGGED_IN_CATEGORY_REDIRECTS_260623) } returns false
    }

    @Test
    fun `willRedirect returns true for unresolvable category path`() {
        val data = CategoryPageUrlData(c1 = "definitely-not-a-real-category")

        assertThat(checker.willRedirect(data)).isTrue()
    }

    @Test
    fun `willRedirect returns false for valid category path with correct casing`() {
        val jewelry = Category(urlId = "Jewelry", subCategories = listOf())
        every { navigationTree.categories } returns listOf(jewelry)

        val data = CategoryPageUrlData(c1 = "Jewelry")

        assertThat(checker.willRedirect(data)).isFalse()
    }

    @Test
    fun `willRedirect returns true for valid category path with wrong casing`() {
        val jewelry = Category(urlId = "Jewelry", subCategories = listOf())
        every { navigationTree.categories } returns listOf(jewelry)

        val data = CategoryPageUrlData(c1 = "jewelry")

        assertThat(checker.willRedirect(data)).isTrue()
    }

    @Test
    fun `willRedirect returns true for gift ideas hub`() {
        val data = CategoryPageUrlData(c1 = CategoryNames.GIFT_IDEAS)

        assertThat(checker.willRedirect(data)).isTrue()
    }

    @Test
    fun `willRedirect returns true when page query param is invalid`() {
        givenJewelryRequestWithQueryParams(QueryParameters.of("page" to "0", "navigationPath" to "Jewelry"))

        assertThat(checker.willRedirect(CategoryPageUrlData(c1 = "Jewelry"))).isTrue()
    }

    @Test
    fun `willRedirect returns false when query params have no page or filters`() {
        givenJewelryRequestWithQueryParams(QueryParameters.of("navigationPath" to "Jewelry"))

        assertThat(checker.willRedirect(CategoryPageUrlData(c1 = "Jewelry"))).isFalse()
    }

    @Test
    fun `willRedirect returns false when page query param is valid`() {
        givenJewelryRequestWithQueryParams(QueryParameters.of("page" to "2"))

        assertThat(checker.willRedirect(CategoryPageUrlData(c1 = "Jewelry"))).isFalse()
    }

    @Test
    fun `willRedirect returns true when page query param is empty`() {
        givenJewelryRequestWithQueryParams(QueryParameters.of("page" to ""))

        assertThat(checker.willRedirect(CategoryPageUrlData(c1 = "Jewelry"))).isTrue()
    }

    @Test
    fun `willRedirect returns true when page query param repeats`() {
        givenJewelryRequestWithQueryParams(QueryParameters.of("page" to listOf("2", "3")))

        assertThat(checker.willRedirect(CategoryPageUrlData(c1 = "Jewelry"))).isTrue()
    }

    @Test
    fun `willRedirect returns true when maker value filter has uppercase letters`() {
        givenJewelryRequestWithQueryParams(QueryParameters.of("filters" to "maker_value:Made_In_Usa"))

        assertThat(checker.willRedirect(CategoryPageUrlData(c1 = "Jewelry"))).isTrue()
    }

    @Test
    fun `willRedirect returns false when maker value filter is lowercase`() {
        givenJewelryRequestWithQueryParams(QueryParameters.of("filters" to "maker_value:made_in_usa"))

        assertThat(checker.willRedirect(CategoryPageUrlData(c1 = "Jewelry"))).isFalse()
    }

    private fun givenJewelryRequestWithQueryParams(queryParams: QueryParameters) {
        every { navigationTree.categories } returns listOf(Category(urlId = "Jewelry", subCategories = listOf()))
        val requestInformation = mockk<RequestInformation>()
        every { requestInformation.decodedQueryParams } returns queryParams
        every { actionScopedRequestInformation.getIfInScope() } returns requestInformation
    }
}
