package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.proto.data.SearchMakerProductsRequest.ClientSize
import com.faire.search.settings.BrandPageHideCategoryFiltersAfterSearchXpSetting.BRAND_PAGE_HIDE_CATEGORY_FILTERS_AFTER_SEARCH_XP_261203
import com.faire.search.settings.BrandPageHideFiltersForSmallCatalogsXpSetting.BRAND_PAGE_HIDE_FILTERS_FOR_SMALL_CATALOGS_XP_261203
import com.faire.settings.Settings
import com.faire.settings.definitions.ExperimentSetting
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private val SMALL_CATALOG_XP = BRAND_PAGE_HIDE_FILTERS_FOR_SMALL_CATALOGS_XP_261203
private val SEARCH_XP = BRAND_PAGE_HIDE_CATEGORY_FILTERS_AFTER_SEARCH_XP_261203

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageCategoryRailCollapseResolverTest {
    private val settings = mockk<Settings>()
    private val resolver = BrandPageCategoryRailCollapseResolver(settings)
    private val sessionData = mockk<RetailerSessionData> {
        every { retailerToken } returns Token.generate<RETAILER>()
    }

    @AfterEach
    fun neverRecordsAssignmentOnTheServer() {
        verify(exactly = 0) { settings.getAndRecordAssignment(any<RetailerSessionData>(), SMALL_CATALOG_XP) }
        verify(exactly = 0) { settings.getAndRecordAssignment(any<RetailerSessionData>(), SEARCH_XP) }
    }

    @Test
    fun `closes the rail and assigns on view for a treatment retailer on a catalog with fewer than ten products`() {
        stubXp(SMALL_CATALOG_XP, true)

        val decision = resolve(catalogProductCount = 9L, railCategoryNodeCount = 3)

        assertThat(decision.isClosedByDefault).isTrue()
        assertThat(decision.settingsToAssignOnView).containsExactly(SMALL_CATALOG_XP.name)
    }

    @Test
    fun `closes the rail and assigns on view for a treatment retailer when the rail shows one category`() {
        stubXp(SMALL_CATALOG_XP, true)

        val decision = resolve(catalogProductCount = 50L, railCategoryNodeCount = 1)

        assertThat(decision.isClosedByDefault).isTrue()
        assertThat(decision.settingsToAssignOnView).containsExactly(SMALL_CATALOG_XP.name)
    }

    @Test
    fun `keeps the rail open and assigns on view for a control retailer on a small catalog`() {
        stubXp(SMALL_CATALOG_XP, false)

        val decision = resolve(catalogProductCount = 3L, railCategoryNodeCount = 1)

        assertThat(decision.isClosedByDefault).isFalse()
        assertThat(decision.settingsToAssignOnView).containsExactly(SMALL_CATALOG_XP.name)
    }

    @Test
    fun `is not eligible for a catalog with ten or more products and several categories`() {
        stubXp(SMALL_CATALOG_XP, true)

        assertThat(resolve(catalogProductCount = 10L, railCategoryNodeCount = 2))
            .isEqualTo(BrandPageCategoryRailCollapseDecision.NOT_ELIGIBLE)
        assertThat(resolve(catalogProductCount = null, railCategoryNodeCount = 2))
            .isEqualTo(BrandPageCategoryRailCollapseDecision.NOT_ELIGIBLE)
    }

    @Test
    fun `is not eligible when the rail is unavailable`() {
        stubXp(SMALL_CATALOG_XP, true)

        val decision = resolve(catalogProductCount = 3L, railCategoryNodeCount = 1, isCategoryRailAvailable = false)

        assertThat(decision).isEqualTo(BrandPageCategoryRailCollapseDecision.NOT_ELIGIBLE)
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `assigns only the search XP on view for a desktop search and closes the rail in treatment`(isTreatment: Boolean) {
        stubXp(SEARCH_XP, isTreatment)
        stubXp(SMALL_CATALOG_XP, true)

        val decision = resolve(query = "chairs", catalogProductCount = 3L, railCategoryNodeCount = 1)

        assertThat(decision.isClosedByDefault).isEqualTo(isTreatment)
        assertThat(decision.settingsToAssignOnView).containsExactly(SEARCH_XP.name)
    }

    @Test
    fun `uses the search XP on a desktop search when the rail is unavailable`() {
        stubXp(SEARCH_XP, true)

        val decision = resolve(
            query = "chairs",
            catalogProductCount = 50L,
            railCategoryNodeCount = 3,
            isCategoryRailAvailable = false,
        )

        assertThat(decision.isClosedByDefault).isTrue()
        assertThat(decision.settingsToAssignOnView).containsExactly(SEARCH_XP.name)
    }

    @Test
    fun `does not use the search XP without a query or off desktop`() {
        stubXp(SEARCH_XP, true)

        assertThat(resolve(query = " ", catalogProductCount = 50L, railCategoryNodeCount = 3))
            .isEqualTo(BrandPageCategoryRailCollapseDecision.NOT_ELIGIBLE)
        assertThat(
            resolve(
                clientSize = ClientSize.MOBILE,
                query = "chairs",
                catalogProductCount = 50L,
                railCategoryNodeCount = 3,
                isCategoryRailAvailable = false,
            ),
        ).isEqualTo(BrandPageCategoryRailCollapseDecision.NOT_ELIGIBLE)
    }

    @Test
    fun `is not eligible for either XP without a retailer session`() {
        val nonRetailerSession = mockk<SessionData> { every { retailerToken } returns null }

        val decision = resolver.resolve(
            sessionData = nonRetailerSession,
            clientSize = ClientSize.DESKTOP,
            query = "chairs",
            isCategoryRailAvailable = true,
            catalogProductCount = 3L,
            railCategoryNodeCount = 1,
        )

        assertThat(decision).isEqualTo(BrandPageCategoryRailCollapseDecision.NOT_ELIGIBLE)
    }

    private fun resolve(
        catalogProductCount: Long?,
        railCategoryNodeCount: Int,
        clientSize: ClientSize = ClientSize.DESKTOP,
        query: String? = null,
        isCategoryRailAvailable: Boolean = true,
    ): BrandPageCategoryRailCollapseDecision {
        return resolver.resolve(
            sessionData = sessionData,
            clientSize = clientSize,
            query = query,
            isCategoryRailAvailable = isCategoryRailAvailable,
            catalogProductCount = catalogProductCount,
            railCategoryNodeCount = railCategoryNodeCount,
        )
    }

    private fun stubXp(setting: ExperimentSetting<Boolean, RetailerSessionData>, value: Boolean) {
        every { settings.get(any<RetailerSessionData>(), setting) } returns value
    }
}
