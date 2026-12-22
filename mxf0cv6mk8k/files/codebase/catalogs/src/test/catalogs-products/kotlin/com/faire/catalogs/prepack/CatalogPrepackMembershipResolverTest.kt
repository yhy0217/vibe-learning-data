package com.faire.catalogs.prepack

import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries.PrepackItemOfProduct
import com.faire.catalogs.prepack.service.CatalogPrepackMembershipResolver.resolveMembership
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.ProductCollection.State.DRAFT
import com.faire.proto.data.ProductCollection.State.PUBLISHED
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PREPACKS)
internal class CatalogPrepackMembershipResolverTest {
    private val small = Token.generate<PRODUCT_OPTION>()
    private val medium = Token.generate<PRODUCT_OPTION>()
    private val large = Token.generate<PRODUCT_OPTION>()
    private val packA = Token.generate<PREPACK>()
    private val packB = Token.generate<PREPACK>()

    @Test
    fun `sizes of a sellable published pack keep their per-pack units`() {
        val membership = resolveMembership(
            prepackItems = listOf(
                PrepackItemOfProduct(PUBLISHED, packA, small, 1L),
                PrepackItemOfProduct(PUBLISHED, packA, medium, 2L),
            ),
            availableQuantityByOptionToken = mapOf(small to quantity(5), medium to quantity(4)),
            allowSalesWhenOutOfStock = false,
        )

        assertThat(membership.hasPublishedPrepack).isTrue()
        assertThat(membership.minUnitsPerSellablePackByOptionToken).isEqualTo(mapOf(small to 1L, medium to 2L))
        assertThat(membership.unsellableOnlyOptionTokens).isEmpty()
    }

    @Test
    fun `sizes of a sold-out published pack are unsellable-only`() {
        val membership = resolveMembership(
            prepackItems = listOf(
                PrepackItemOfProduct(PUBLISHED, packA, small, 1L),
                PrepackItemOfProduct(PUBLISHED, packA, medium, 2L),
            ),
            availableQuantityByOptionToken = mapOf(small to quantity(5), medium to quantity(1)),
            allowSalesWhenOutOfStock = false,
        )

        assertThat(membership.hasPublishedPrepack).isTrue()
        assertThat(membership.minUnitsPerSellablePackByOptionToken).isEmpty()
        assertThat(membership.unsellableOnlyOptionTokens).containsExactlyInAnyOrder(small.id, medium.id)
    }

    @Test
    fun `a size in both a sold-out and a sellable pack takes its units from the sellable one`() {
        val membership = resolveMembership(
            prepackItems = listOf(
                PrepackItemOfProduct(PUBLISHED, packA, small, 1L),
                PrepackItemOfProduct(PUBLISHED, packA, large, 1L),
                PrepackItemOfProduct(PUBLISHED, packB, small, 3L),
                PrepackItemOfProduct(PUBLISHED, packB, medium, 1L),
            ),
            availableQuantityByOptionToken = mapOf(small to quantity(10), medium to quantity(0), large to quantity(4)),
            allowSalesWhenOutOfStock = false,
        )

        assertThat(membership.minUnitsPerSellablePackByOptionToken).isEqualTo(mapOf(small to 1L, large to 1L))
        assertThat(membership.unsellableOnlyOptionTokens).containsExactly(medium.id)
    }

    @Test
    fun `draft packs never make a size sellable`() {
        val membership = resolveMembership(
            prepackItems = listOf(PrepackItemOfProduct(DRAFT, packA, small, 1L)),
            availableQuantityByOptionToken = mapOf(small to quantity(10)),
            allowSalesWhenOutOfStock = false,
        )

        assertThat(membership.hasPublishedPrepack).isFalse()
        assertThat(membership.unsellableOnlyOptionTokens).containsExactly(small.id)
    }

    @Test
    fun `continue-selling and untracked packs stay sellable`() {
        val continueSelling = resolveMembership(
            prepackItems = listOf(PrepackItemOfProduct(PUBLISHED, packA, small, 2L)),
            availableQuantityByOptionToken = mapOf(small to quantity(0)),
            allowSalesWhenOutOfStock = true,
        )
        val untracked = resolveMembership(
            prepackItems = listOf(PrepackItemOfProduct(PUBLISHED, packA, small, 2L)),
            availableQuantityByOptionToken = mapOf(small to InventoryQuantity.Untracked),
            allowSalesWhenOutOfStock = false,
        )

        assertThat(continueSelling.unsellableOnlyOptionTokens).isEmpty()
        assertThat(untracked.unsellableOnlyOptionTokens).isEmpty()
    }

    private fun quantity(units: Long): InventoryQuantity = InventoryQuantity.Quantity(units)
}
