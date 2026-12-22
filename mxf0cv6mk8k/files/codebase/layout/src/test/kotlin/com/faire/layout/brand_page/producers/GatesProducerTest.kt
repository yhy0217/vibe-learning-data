package com.faire.layout.brand_page.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.brand_page.BrandPageGridPageTemplates
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest.Surface
import com.faire.proto.data.GetBrandPageSDUIRefinementsRequest.ClientSize
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val ALL_PRODUCTS_KEY = "category:All Products"
private const val SORTING_KEY = "sorting:newest"

@TagProductArea(ProductArea.BRAND_PAGE)
internal class GatesProducerTest {
    private val producer = GatesProducer()

    @Test
    fun `shows nav carousel on mobile landing when nav ux treatment is on`() {
        assertThat(showNavCarousel(clientSize = ClientSize.MOBILE, surface = Surface.LANDING)).isTrue()
    }

    @Test
    fun `shows nav carousel on the All Products tab`() {
        assertThat(
            showNavCarousel(
                clientSize = ClientSize.MOBILE,
                surface = Surface.LANDING,
                filterKeys = listOf(ALL_PRODUCTS_KEY),
            ),
        ).isTrue()
    }

    @Test
    fun `shows nav carousel when only sorting is applied on the All Products tab`() {
        assertThat(
            showNavCarousel(
                clientSize = ClientSize.MOBILE,
                surface = Surface.LANDING,
                filterKeys = listOf(ALL_PRODUCTS_KEY, SORTING_KEY),
            ),
        ).isTrue()
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "category:Bestsellers",
            "category:New Arrivals",
            "category:Customizable",
            "category:Sale",
            "category:New Arrivals?lid=hq81uu06blvz",
            "category:women|apparel_2",
            "category:preorder:fall_2026",
        ],
    )
    fun `hides nav carousel when a category other than All Products is selected`(categoryKey: String) {
        assertThat(
            showNavCarousel(
                clientSize = ClientSize.MOBILE,
                surface = Surface.LANDING,
                filterKeys = listOf(categoryKey, SORTING_KEY),
            ),
        ).isFalse()
    }

    @Test
    fun `hides nav carousel when clientSize is DESKTOP`() {
        assertThat(showNavCarousel(clientSize = ClientSize.DESKTOP, surface = Surface.LANDING)).isFalse()
    }

    @Test
    fun `hides nav carousel when clientSize is unset`() {
        assertThat(showNavCarousel(clientSize = null, surface = Surface.LANDING)).isFalse()
    }

    @Test
    fun `hides nav carousel when pageNumber is not 1`() {
        assertThat(
            showNavCarousel(clientSize = ClientSize.MOBILE, pageNumber = 2L, surface = Surface.LANDING),
        ).isFalse()
    }

    @Test
    fun `hides nav carousel when a query is present`() {
        assertThat(
            showNavCarousel(clientSize = ClientSize.MOBILE, query = "candles", surface = Surface.LANDING),
        ).isFalse()
    }

    @Test
    fun `hides nav carousel when surface is unset`() {
        assertThat(showNavCarousel(clientSize = ClientSize.MOBILE, surface = null)).isFalse()
    }

    @Test
    fun `hides nav carousel when surface is SURFACE_UNKNOWN`() {
        assertThat(showNavCarousel(clientSize = ClientSize.MOBILE, surface = Surface.SURFACE_UNKNOWN)).isFalse()
    }

    @Test
    fun `hides nav carousel when surface is CATEGORY_NAVIGATION`() {
        assertThat(showNavCarousel(clientSize = ClientSize.MOBILE, surface = Surface.CATEGORY_NAVIGATION)).isFalse()
    }

    @Test
    fun `hides nav carousel when surface is SEARCH`() {
        assertThat(showNavCarousel(clientSize = ClientSize.MOBILE, surface = Surface.SEARCH)).isFalse()
    }

    @Test
    fun `hides nav carousel for native mobile apps`() {
        assertThat(
            showNavCarousel(clientSize = ClientSize.MOBILE, surface = Surface.LANDING, isMobileApp = true),
        ).isFalse()
    }

    @Test
    fun `hides nav carousel when brand page nav ux treatment is off`() {
        assertThat(
            showNavCarousel(
                clientSize = ClientSize.MOBILE,
                surface = Surface.LANDING,
                isNavUxTreatment = false,
            ),
        ).isFalse()
    }

    private fun showNavCarousel(
        clientSize: ClientSize?,
        pageNumber: Long = 1L,
        query: String? = null,
        filterKeys: List<String> = listOf(),
        surface: Surface? = null,
        isNavUxTreatment: Boolean = true,
        isMobileApp: Boolean = false,
    ): Boolean {
        return producer.produces(
            clientSize = clientSize,
            pageNumber = pageNumber,
            query = query,
            filterKeys = filterKeys,
            surface = surface,
            pageTemplates = BrandPageGridPageTemplates(isNavUxTreatment = isNavUxTreatment),
            requestInformation = mockk { every { this@mockk.isMobileApp } returns isMobileApp },
        ).showNavCarousel
    }
}
