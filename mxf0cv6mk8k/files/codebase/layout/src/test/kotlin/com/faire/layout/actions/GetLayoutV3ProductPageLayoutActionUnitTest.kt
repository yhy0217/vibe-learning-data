package com.faire.layout.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_page.ProductPageLayoutFetcher
import com.faire.layout.product_page.ProductPageSduiPageFetcher
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandPageSearchContext
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ViewLayout
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val PRODUCT_TOKEN = "p_123"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class GetLayoutV3ProductPageLayoutActionUnitTest {
    private val productPageSduiPageFetcher = mockk<ProductPageSduiPageFetcher>()
    private val fetchedRequests = mutableListOf<ProductPageLayoutRequest>()

    private val action = GetLayoutV3ProductPageLayoutAction(
        consolidatedProductPageLayoutFetcher = mockk<ProductPageLayoutFetcher>(),
        productPageSduiPageFetcher = productPageSduiPageFetcher,
        transactor = mockk<Transactor>(relaxed = true),
    )

    init {
        every { productPageSduiPageFetcher.getSDUIPage(any()) } answers {
            fetchedRequests.add(firstArg())
            ViewLayout()
        }
    }

    @Test
    fun `brand search query and filters become the brand page search context`() {
        productPageSDUI(brandSearchQuery = "candles", brandSearchFilters = listOf("category:Home Decor"))

        assertThat(fetchedRequests.single().brandPageSearchContext).isEqualTo(
            BrandPageSearchContext(query = "candles", filterKeys = listOf("category:Home Decor")),
        )
    }

    @Test
    fun `bS suggestions becomes the suggestions origin`() {
        productPageSDUI(brandSearchQuery = "candles", brandSearchFilters = null, brandSearchOrigin = "SUGGESTIONS")

        assertThat(fetchedRequests.single().brandPageSearchContext?.origin)
            .isEqualTo(BrandPageSearchContext.Origin.SUGGESTIONS)
    }

    @Test
    fun `blank bS leaves the origin unset`() {
        productPageSDUI(brandSearchQuery = "candles", brandSearchFilters = null, brandSearchOrigin = "")

        assertThat(fetchedRequests.single().brandPageSearchContext?.origin).isNull()
    }

    @Test
    fun `brand search query without filters becomes a context with no filter keys`() {
        productPageSDUI(brandSearchQuery = "candles", brandSearchFilters = null)

        assertThat(fetchedRequests.single().brandPageSearchContext).isEqualTo(
            BrandPageSearchContext(query = "candles", filterKeys = listOf()),
        )
    }

    @Test
    fun `no brand search query leaves the brand page search context unset`() {
        productPageSDUI(brandSearchQuery = null, brandSearchFilters = listOf("category:Home Decor"))

        with(fetchedRequests.single()) {
            assertThat(brandPageSearchContext).isNull()
            assertThat(productToken).isEqualTo(PRODUCT_TOKEN)
        }
    }

    private fun productPageSDUI(
        brandSearchQuery: String?,
        brandSearchFilters: List<String>?,
        brandSearchOrigin: String? = null,
    ): ViewLayout =
        action.apiProductPageSDUI(
            productToken = PRODUCT_TOKEN,
            gridSize = null,
            layoutElementsDataLimit = null,
            sduiVersion = null,
            referringProductBasedCollectionToken = null,
            parentImpressionId = null,
            brandSearchQuery = brandSearchQuery,
            brandSearchFilters = brandSearchFilters,
            brandSearchOrigin = brandSearchOrigin,
        )
}
