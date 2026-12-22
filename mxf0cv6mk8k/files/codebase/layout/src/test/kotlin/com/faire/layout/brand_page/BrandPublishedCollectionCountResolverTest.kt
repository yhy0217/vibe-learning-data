package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.brand_page.BrandPublishedCollectionCountResolver.ProductFilterData
import com.faire.layout.persistence.ProductBasedCollectionQueries.PublishedCollectionItem
import com.faire.proto.data.Product
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPublishedCollectionCountResolverTest {
    private val collectionA = Token.generate<PRODUCT_BASED_COLLECTION>()
    private val collectionB = Token.generate<PRODUCT_BASED_COLLECTION>()

    @Test
    fun `counts a collection when at least one published item survives, ignoring unpublished items`() {
        val published = product(lifecycleState = Product.LifecycleState.PUBLISHED)
        val unpublished = product(lifecycleState = Product.LifecycleState.UNPUBLISHED)

        val result = BrandPublishedCollectionCountResolver.resolve(
            items = listOf(
                item(collectionA, unpublished.first),
                item(collectionA, published.first),
                item(collectionB, unpublished.first),
            ),
            productFilterData = mapOf(published, unpublished),
            geoRestrictedProductTokens = setOf(),
            excludeTaxonomyTypeTokens = setOf(),
            canViewPreorderProducts = true,
        )

        // collectionA has a surviving published item; collectionB's only item is unpublished.
        assertThat(result.count).isEqualTo(1L)
    }

    @Test
    fun `excludes products whose taxonomy type is restricted, but keeps null taxonomy types`() {
        val excludedType = Token.generate<TAXONOMY_TYPE>()
        val restricted = product(taxonomyTypeToken = excludedType)
        val nullTaxonomy = product(taxonomyTypeToken = null)

        val result = BrandPublishedCollectionCountResolver.resolve(
            items = listOf(
                item(collectionA, restricted.first),
                item(collectionB, nullTaxonomy.first),
            ),
            productFilterData = mapOf(restricted, nullTaxonomy),
            geoRestrictedProductTokens = setOf(),
            excludeTaxonomyTypeTokens = setOf(excludedType),
            canViewPreorderProducts = true,
        )

        // Only the null-taxonomy collection survives the exclusion.
        assertThat(result.count).isEqualTo(1L)
    }

    @Test
    fun `excludes products with an active geo restriction for the retailer`() {
        val geoRestricted = product()
        val visible = product()

        val result = BrandPublishedCollectionCountResolver.resolve(
            items = listOf(
                item(collectionA, geoRestricted.first),
                item(collectionB, visible.first),
            ),
            productFilterData = mapOf(geoRestricted, visible),
            geoRestrictedProductTokens = setOf(geoRestricted.first),
            excludeTaxonomyTypeTokens = setOf(),
            canViewPreorderProducts = true,
        )

        assertThat(result.count).isEqualTo(1L)
        assertThat(result.visibleCollectionTokens).containsExactly(collectionB)
    }

    @Test
    fun `applies the preorder gate only when the viewer cannot see preorder products`() {
        val preorderOnly = product(immediatelyOrderableOptionsCount = 0L)
        val items = listOf(item(collectionA, preorderOnly.first))
        val data = mapOf(preorderOnly)

        // Cannot view preorder -> preorder-only product is excluded.
        assertThat(
            BrandPublishedCollectionCountResolver.resolve(
                items = items,
                productFilterData = data,
                geoRestrictedProductTokens = setOf(),
                excludeTaxonomyTypeTokens = setOf(),
                canViewPreorderProducts = false,
            ).count,
        ).isEqualTo(0L)

        // Can view preorder -> counted.
        assertThat(
            BrandPublishedCollectionCountResolver.resolve(
                items = items,
                productFilterData = data,
                geoRestrictedProductTokens = setOf(),
                excludeTaxonomyTypeTokens = setOf(),
                canViewPreorderProducts = true,
            ).count,
        ).isEqualTo(1L)
    }

    @Test
    fun `excludes products that are not replicated locally`() {
        val missingProductToken = Token.generate<PRODUCT>()

        val result = BrandPublishedCollectionCountResolver.resolve(
            items = listOf(item(collectionA, missingProductToken)),
            productFilterData = mapOf(),
            geoRestrictedProductTokens = setOf(),
            excludeTaxonomyTypeTokens = setOf(),
            canViewPreorderProducts = true,
        )

        assertThat(result.count).isEqualTo(0L)
    }

    @Test
    fun `counts a collection once even when multiple of its items survive`() {
        val first = product()
        val second = product()

        val result = BrandPublishedCollectionCountResolver.resolve(
            items = listOf(item(collectionA, first.first), item(collectionA, second.first)),
            productFilterData = mapOf(first, second),
            geoRestrictedProductTokens = setOf(),
            excludeTaxonomyTypeTokens = setOf(),
            canViewPreorderProducts = true,
        )

        assertThat(result.count).isEqualTo(1L)
    }

    @Test
    fun `counts multiple collections each with surviving items`() {
        val productA1 = Token.generate<PRODUCT>()
        val productA2 = Token.generate<PRODUCT>()
        val productB1 = Token.generate<PRODUCT>()
        val items = listOf(
            item(collectionA, productA1),
            item(collectionA, productA2),
            item(collectionB, productB1),
        )

        val result = BrandPublishedCollectionCountResolver.resolve(
            items = items,
            productFilterData = publishedFilterData(productA1, productA2, productB1),
            geoRestrictedProductTokens = setOf(),
            excludeTaxonomyTypeTokens = setOf(),
            canViewPreorderProducts = false,
        )

        assertThat(result.count).isEqualTo(2L)
    }

    @Test
    fun `does not count a collection whose only items are unpublished`() {
        val unpublishedInA = Token.generate<PRODUCT>()
        val publishedInB = Token.generate<PRODUCT>()
        val items = listOf(
            item(collectionA, unpublishedInA),
            item(collectionB, publishedInB),
        )

        val result = BrandPublishedCollectionCountResolver.resolve(
            items = items,
            productFilterData = mapOf(
                unpublishedInA to ProductFilterData(Product.LifecycleState.UNPUBLISHED, null, 1L),
                publishedInB to ProductFilterData(Product.LifecycleState.PUBLISHED, null, 1L),
            ),
            geoRestrictedProductTokens = setOf(),
            excludeTaxonomyTypeTokens = setOf(),
            canViewPreorderProducts = false,
        )

        assertThat(result.count).isEqualTo(1L)
    }

    private fun item(
        collectionToken: Token<PRODUCT_BASED_COLLECTION>,
        productToken: Token<PRODUCT>,
    ): PublishedCollectionItem = PublishedCollectionItem(
        collectionToken = collectionToken,
        productToken = productToken,
    )

    private fun product(
        lifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>? = null,
        immediatelyOrderableOptionsCount: Long = 1L,
    ): Pair<Token<PRODUCT>, ProductFilterData> {
        return Token.generate<PRODUCT>() to ProductFilterData(
            lifecycleState = lifecycleState,
            taxonomyTypeToken = taxonomyTypeToken,
            immediatelyOrderableOptionsCount = immediatelyOrderableOptionsCount,
        )
    }

    private fun publishedFilterData(vararg productTokens: Token<PRODUCT>): Map<Token<PRODUCT>, ProductFilterData> =
        productTokens.associateWith { ProductFilterData(Product.LifecycleState.PUBLISHED, null, 1L) }
}
