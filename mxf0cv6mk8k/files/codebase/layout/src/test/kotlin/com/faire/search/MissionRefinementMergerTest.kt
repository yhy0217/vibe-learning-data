package com.faire.search

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FilterSection
import com.faire.proto.data.FilterSection.FieldName.BRAND
import com.faire.proto.data.FilterSection.FieldName.PRODUCT_ATTRIBUTE
import com.faire.proto.data.FilterSection.FieldName.WHOLESALE_PRICE
import com.faire.proto.data.RefinementContainer
import com.faire.proto.data.RefinementPill
import com.faire.proto.data.RefinementSection
import com.faire.proto.data.SearchProductFilterSectionsRpcResponse
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH)
internal class MissionRefinementMergerTest {

    @Test
    fun `unions sections, filter sections and pills, keeping the first copy of shared ones`() {
        val first = response(
            RefinementContainer(
                refinementSections = listOf(section("price", WHOLESALE_PRICE, header = "first price")),
                filterSections = listOf(FilterSection(fieldName = BRAND, displayName = "Brand")),
                refinementPills = listOf(pill("brand", BRAND)),
            ),
            formattedTotalProductsCount = "1,000+",
        )
        val second = response(
            RefinementContainer(
                refinementSections = listOf(
                    section("price", WHOLESALE_PRICE, header = "second price"),
                    section("fragrance", PRODUCT_ATTRIBUTE),
                    section("material", PRODUCT_ATTRIBUTE),
                ),
                filterSections = listOf(
                    FilterSection(fieldName = BRAND, displayName = "Brand"),
                    FilterSection(fieldName = WHOLESALE_PRICE, displayName = "Price"),
                ),
                refinementPills = listOf(pill("brand", BRAND), pill("price", WHOLESALE_PRICE)),
            ),
        )

        val result = MissionRefinementMerger.merge(listOf(first, second))

        assertThat(result?.refinementContainer).isEqualTo(
            RefinementContainer(
                refinementSections = listOf(
                    section("price", WHOLESALE_PRICE, header = "first price"),
                    section("fragrance", PRODUCT_ATTRIBUTE),
                    section("material", PRODUCT_ATTRIBUTE),
                ),
                filterSections = listOf(
                    FilterSection(fieldName = BRAND, displayName = "Brand"),
                    FilterSection(fieldName = WHOLESALE_PRICE, displayName = "Price"),
                ),
                refinementPills = listOf(pill("brand", BRAND), pill("price", WHOLESALE_PRICE)),
            ),
        )
        assertThat(result?.formattedTotalProductsCount).isEqualTo("1,000+")
    }

    @Test
    fun `skips responses without refinements and returns null when none have any`() {
        val withRefinements = response(RefinementContainer(refinementSections = listOf(section("price", WHOLESALE_PRICE))))

        val result = MissionRefinementMerger.merge(
            listOf(
                response(RefinementContainer(), formattedTotalProductsCount = "0"),
                SearchProductFilterSectionsRpcResponse(),
                withRefinements,
            ),
        )

        assertThat(result?.refinementContainer?.refinementSections).containsExactly(section("price", WHOLESALE_PRICE))
        assertThat(result?.formattedTotalProductsCount).isNull()
        assertThat(MissionRefinementMerger.merge(listOf(response(RefinementContainer())))).isNull()
    }

    private fun response(
        container: RefinementContainer,
        formattedTotalProductsCount: String? = null,
    ): SearchProductFilterSectionsRpcResponse = SearchProductFilterSectionsRpcResponse(
        refinementContainer = container,
        formattedTotalProductsCount = formattedTotalProductsCount,
    )

    private fun section(
        id: String,
        fieldName: FilterSection.FieldName,
        header: String? = null,
    ): RefinementSection = RefinementSection(
        singleSelect = RefinementSection.SingleSelect(),
        id = id,
        fieldName = fieldName,
        displayHeader = header,
    )

    private fun pill(id: String, fieldName: FilterSection.FieldName): RefinementPill = RefinementPill(
        toggle = RefinementPill.Toggle(),
        id = id,
        fieldName = fieldName,
    )
}
