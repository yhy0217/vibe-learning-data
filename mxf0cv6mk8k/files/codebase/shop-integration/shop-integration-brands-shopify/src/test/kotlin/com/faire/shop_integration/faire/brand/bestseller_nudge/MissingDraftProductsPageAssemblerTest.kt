package com.faire.shop_integration.faire.brand.bestseller_nudge

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.proto.data.Product
import com.faire.shop_integration.SearchShopifyMissingDraftsRequest
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries.MissingDraftProductOptionRow
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

private const val PAGE_NUMBER = 1
private const val PAGE_SIZE = 25

@TagProductArea(ProductArea.SHOPIFY_BESTSELLER_NUDGE)
internal class MissingDraftProductsPageAssemblerTest {
    @Test
    fun `groups option rows by product and counts options`() {
        val productToken = Token.generate<PRODUCT>()
        val rows = listOf(
            buildRow(productToken = productToken, optionLifecycleState = Product.LifecycleState.DRAFT),
            buildRow(productToken = productToken, optionLifecycleState = Product.LifecycleState.PUBLISHED),
        )

        val response = assemble(rows)

        val product = response.products.single()
        assertThat(product.faireProductToken).isEqualTo(productToken.id)
        assertThat(product.optionCount).isEqualTo(2)
        assertThat(product.unpublishedOptionCount).isEqualTo(1)
    }

    @Test
    fun `marks a product as draft only when the product-level lifecycle is draft`() {
        val draftRows = listOf(
            buildRow(productLifecycleState = Product.LifecycleState.DRAFT, optionLifecycleState = Product.LifecycleState.PUBLISHED),
        )
        val publishedRows = listOf(
            buildRow(productLifecycleState = Product.LifecycleState.PUBLISHED, optionLifecycleState = Product.LifecycleState.DRAFT),
        )

        assertThat(assemble(draftRows).products.single().productIsDraft).isTrue()
        assertThat(assemble(publishedRows).products.single().productIsDraft).isFalse()
    }

    @Test
    fun `counts both draft and unpublished options as unpublished, deduplicated by option token`() {
        val productToken = Token.generate<PRODUCT>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val rows = listOf(
            buildRow(productToken = productToken, optionToken = optionToken, optionLifecycleState = Product.LifecycleState.UNPUBLISHED),
            // Same option token repeated (e.g. matched to multiple POS variants) must only count once.
            buildRow(productToken = productToken, optionToken = optionToken, optionLifecycleState = Product.LifecycleState.UNPUBLISHED),
        )

        assertThat(assemble(rows).products.single().unpublishedOptionCount).isEqualTo(1)
    }

    @Test
    fun `orders products with lower rank first and places null ranks last`() {
        val rankZero = buildRow(posProductExternalId = "ext-0")
        val rankFive = buildRow(posProductExternalId = "ext-5")
        val rankNull = buildRow(posProductExternalId = "ext-null")

        val response = assemble(
            rows = listOf(rankNull, rankFive, rankZero),
            positionByExternalId = mapOf("ext-0" to 0, "ext-5" to 5),
        )

        assertThat(response.products.map { it.faireProductToken }).containsExactly(
            rankZero.faireProductToken.id,
            rankFive.faireProductToken.id,
            rankNull.faireProductToken.id,
        )
        assertThat(response.products.map { it.shopifyRank }).containsExactly(0, 5, null)
    }

    @Test
    fun `breaks rank ties by faireProductId ascending`() {
        val lowerId = buildRow(posProductExternalId = "ext-a", faireProductId = Id.of(1L))
        val higherId = buildRow(posProductExternalId = "ext-b", faireProductId = Id.of(2L))

        val response = assemble(
            rows = listOf(higherId, lowerId),
            positionByExternalId = mapOf("ext-a" to 0, "ext-b" to 0),
        )

        assertThat(response.products.map { it.faireProductToken }).containsExactly(
            lowerId.faireProductToken.id,
            higherId.faireProductToken.id,
        )
    }

    @Test
    fun `marks a product as a bestseller only when its rank is below the threshold`() {
        val bestseller = buildRow(posProductExternalId = "ext-bestseller")
        val nonBestseller = buildRow(posProductExternalId = "ext-non-bestseller")

        val response = assemble(
            rows = listOf(bestseller, nonBestseller),
            positionByExternalId = mapOf(
                "ext-bestseller" to (MissingDraftProductsPageAssembler.BESTSELLER_RANK_THRESHOLD - 1),
                "ext-non-bestseller" to MissingDraftProductsPageAssembler.BESTSELLER_RANK_THRESHOLD,
            ),
        )

        val byToken = response.products.associateBy { it.faireProductToken }
        assertThat(byToken.getValue(bestseller.faireProductToken.id).isBestseller).isTrue()
        assertThat(byToken.getValue(nonBestseller.faireProductToken.id).isBestseller).isFalse()
    }

    @Test
    fun `returns the requested page of sorted products`() {
        val products = (1..3).map { buildRow(posProductExternalId = "ext-$it") }

        val firstPage = assemble(
            rows = products,
            positionByExternalId = products.mapIndexed { index, row -> row.posProductExternalId to index }.toMap(),
            pageNumber = 1,
            pageSize = 2,
        )
        val secondPage = assemble(
            rows = products,
            positionByExternalId = products.mapIndexed { index, row -> row.posProductExternalId to index }.toMap(),
            pageNumber = 2,
            pageSize = 2,
        )

        assertThat(firstPage.paginationData?.totalResults).isEqualTo(3L)
        assertThat(firstPage.paginationData?.pageCount).isEqualTo(2L)
        assertThat(firstPage.products).hasSize(2)
        assertThat(secondPage.products).hasSize(1)
    }

    @Test
    fun `returns an empty page when the requested page is out of range`() {
        val rows = listOf(buildRow())

        val response = assemble(rows = rows, pageNumber = 2, pageSize = 25)

        assertThat(response.paginationData?.totalResults).isEqualTo(1L)
        assertThat(response.products).isEmpty()
    }

    @Test
    fun `returns an empty response when there are no rows`() {
        val response = assemble(rows = listOf())

        assertThat(response.paginationData?.totalResults).isEqualTo(0L)
        assertThat(response.paginationData?.pageCount).isEqualTo(0L)
        assertThat(response.products).isEmpty()
    }

    @ParameterizedTest
    @MethodSource("nameQueryCases")
    fun `keeps only products whose name contains the query, ignoring case and surrounding spaces`(
        nameQuery: String?,
        expectedNames: List<String>,
    ) {
        val rows = listOf("Lavender Candle", "Cedar Soap", "Candle Wick Trimmer").map { buildRow(name = it) }

        val response = assemble(rows = rows, nameQuery = nameQuery)

        assertThat(response.products.map { it.name }).containsExactlyInAnyOrderElementsOf(expectedNames)
        assertThat(response.paginationData?.totalResults).isEqualTo(expectedNames.size.toLong())
    }

    @ParameterizedTest
    @MethodSource("sortByCases")
    fun `orders products by name for alphabetical sorts and by rank otherwise`(
        sortBy: SearchShopifyMissingDraftsRequest.SortBy?,
        expectedNames: List<String>,
    ) {
        val rows = listOf("Banana", "apple", "Cherry").map { buildRow(name = it, posProductExternalId = it) }

        val response = assemble(
            rows = rows,
            positionByExternalId = mapOf("Banana" to 0, "apple" to 1, "Cherry" to 2),
            sortBy = sortBy,
        )

        assertThat(response.products.map { it.name }).containsExactlyElementsOf(expectedNames)
    }

    private fun assemble(
        rows: List<MissingDraftProductOptionRow>,
        positionByExternalId: Map<String, Int> = mapOf(),
        nameQuery: String? = null,
        sortBy: SearchShopifyMissingDraftsRequest.SortBy? = null,
        pageNumber: Int = PAGE_NUMBER,
        pageSize: Int = PAGE_SIZE,
    ) = MissingDraftProductsPageAssembler.assemble(
        rows = rows,
        positionByExternalId = positionByExternalId,
        nameQuery = nameQuery,
        sortBy = sortBy,
        pageNumber = pageNumber,
        pageSize = pageSize,
    )

    private fun buildRow(
        productToken: Token<PRODUCT> = Token.generate(),
        faireProductId: Id<DbFaireBrandProduct> = Id.generate(),
        name: String = "Product name",
        imageUrl: String? = null,
        posProductExternalId: String = "pos-external-id",
        optionToken: Token<PRODUCT_OPTION> = Token.generate(),
        productLifecycleState: Product.LifecycleState = Product.LifecycleState.DRAFT,
        optionLifecycleState: Product.LifecycleState = Product.LifecycleState.DRAFT,
    ): MissingDraftProductOptionRow {
        return MissingDraftProductOptionRow(
            faireProductToken = productToken,
            faireProductId = faireProductId,
            name = name,
            imageUrl = imageUrl,
            posProductExternalId = posProductExternalId,
            faireProductOptionToken = optionToken,
            faireProductLifecycleState = productLifecycleState,
            faireProductOptionLifecycleState = optionLifecycleState,
        )
    }

    companion object {
        @JvmStatic
        fun nameQueryCases(): List<Arguments> = listOf(
            Arguments.of("candle", listOf("Lavender Candle", "Candle Wick Trimmer")),
            Arguments.of(" SOAP ", listOf("Cedar Soap")),
            Arguments.of("matcha", listOf<String>()),
            Arguments.of("   ", listOf("Lavender Candle", "Cedar Soap", "Candle Wick Trimmer")),
            Arguments.of(null, listOf("Lavender Candle", "Cedar Soap", "Candle Wick Trimmer")),
        )

        @JvmStatic
        fun sortByCases(): List<Arguments> = listOf(
            Arguments.of(SearchShopifyMissingDraftsRequest.SortBy.A_TO_Z, listOf("apple", "Banana", "Cherry")),
            Arguments.of(SearchShopifyMissingDraftsRequest.SortBy.Z_TO_A, listOf("Cherry", "Banana", "apple")),
            Arguments.of(SearchShopifyMissingDraftsRequest.SortBy.MOST_RELEVANT, listOf("Banana", "apple", "Cherry")),
            Arguments.of(SearchShopifyMissingDraftsRequest.SortBy.SORT_BY_UNKNOWN, listOf("Banana", "apple", "Cherry")),
            Arguments.of(null, listOf("Banana", "apple", "Cherry")),
        )
    }
}
