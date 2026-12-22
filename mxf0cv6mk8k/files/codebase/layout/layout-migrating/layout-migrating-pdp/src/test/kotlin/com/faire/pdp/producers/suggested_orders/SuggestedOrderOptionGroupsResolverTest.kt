package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product.SellingMethod
import com.faire.proto.data.Product.SellingMethod.PER_STYLE_MOQ
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val OPEN_SIZING_MOQ = 6L
private const val PRODUCT_MOQ = 8L
private const val PREPACK_MOQ = 1L

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class SuggestedOrderOptionGroupsResolverTest {
    private val sectionTitle = "Recommended for you"

    private fun resolve(
        rows: List<SuggestedOrderRow>,
        productView: SuggestedOrdersProductView,
    ): List<SuggestedOrderOptionGroupSpec> = SuggestedOrderOptionGroupsResolver.resolve(rows, productView, sectionTitle)

    @Test
    fun `splits open-sizing rows into one group per style`() {
        val blue = row(styleName = "Blue", sellingMethod = PER_STYLE_MOQ, quantity = 2L)
        val red = row(styleName = "Red", sellingMethod = PER_STYLE_MOQ, quantity = 3L)

        val groups = resolve(listOf(blue, red), openSizingView())

        assertThat(groups.map { it.title }).containsExactly("Blue", "Red")
        assertThat(groups.map { it.minimumOrderQuantity }).containsOnly(OPEN_SIZING_MOQ)
        assertThat(groups[0].rows).containsExactly(blue)
        assertThat(groups[1].rows).containsExactly(red)
    }

    /**
     * The per-style minimum is met within a style, so merging two open-sizing styles would let
     * sizes of one pay for the other even though both carry the same number.
     */
    @Test
    fun `keeps open-sizing styles apart even though they share a minimum`() {
        val groups = resolve(
            rows = listOf(
                row(styleName = "Blue", sellingMethod = PER_STYLE_MOQ),
                row(styleName = "Red", sellingMethod = PER_STYLE_MOQ),
            ),
            productView = openSizingView(),
        )

        assertThat(groups).hasSize(2)
    }

    @Test
    fun `collapses to one section-titled group when every style is sold the same way`() {
        val blue = row(styleName = "Blue")
        val red = row(styleName = "Red")

        val groups = resolve(listOf(blue, red), productView(productMinimumOrderQuantity = PRODUCT_MOQ))

        with(groups.single()) {
            assertThat(title).isEqualTo(sectionTitle)
            assertThat(minimumOrderQuantity).isEqualTo(PRODUCT_MOQ)
            assertThat(rows).containsExactly(blue, red)
        }
    }

    /**
     * Packs of different styles are one row each at a minimum of one pack, so splitting them by
     * style would say nothing the row titles do not already say.
     */
    @Test
    fun `collapses prepacks of different styles into one group`() {
        val groups = resolve(
            rows = listOf(prepackRow(styleName = "Blue"), prepackRow(styleName = "Red")),
            productView = productView(productMinimumOrderQuantity = PRODUCT_MOQ),
        )

        with(groups.single()) {
            assertThat(title).isEqualTo(sectionTitle)
            assertThat(minimumOrderQuantity).isEqualTo(PREPACK_MOQ)
        }
    }

    @Test
    fun `splits by style when a prepack style sits beside one sold by the item`() {
        val groups = resolve(
            rows = listOf(prepackRow(styleName = "Blue"), row(styleName = "Navy")),
            productView = productView(productMinimumOrderQuantity = PRODUCT_MOQ),
        )

        assertThat(groups.map { it.title }).containsExactly("Blue", "Navy")
        assertThat(groups.map { it.minimumOrderQuantity }).containsExactly(PREPACK_MOQ, PRODUCT_MOQ)
    }

    /**
     * A pack and a loose item are bought differently even when both are addable one at a time, so
     * matching minimums are not on their own a reason to present them as one list.
     */
    @Test
    fun `splits by style when the selling methods differ but the minimums agree`() {
        val groups = resolve(
            rows = listOf(prepackRow(styleName = "Blue"), row(styleName = "Navy", minimumOrderQuantity = PREPACK_MOQ)),
            productView = productView(),
        )

        assertThat(groups.map { it.title }).containsExactly("Blue", "Navy")
        assertThat(groups.map { it.minimumOrderQuantity }).containsOnly(PREPACK_MOQ)
    }

    @Test
    fun `splits by style when a prepack style sits beside an open-sizing one`() {
        val groups = resolve(
            rows = listOf(prepackRow(styleName = "Blue"), row(styleName = "Navy", sellingMethod = PER_STYLE_MOQ)),
            productView = openSizingView(),
        )

        assertThat(groups.map { it.title }).containsExactly("Blue", "Navy")
        assertThat(groups.map { it.minimumOrderQuantity }).containsExactly(PREPACK_MOQ, OPEN_SIZING_MOQ)
    }

    /**
     * The catalog builds a pack's fake option from one of its members, so the pack wears that
     * member's style name while keeping a minimum of one pack. A style sold in packs reports
     * `PREPACK` for its members too, so the member the retailer bought loose before the brand
     * moved the style over sits beside the pack under one style name, holding the product's
     * minimum rather than the pack's.
     */
    @Test
    fun `splits a style whose rows meet different minimums`() {
        val pack = prepackRow(styleName = "Blue")
        val loose = row(
            styleName = "Blue",
            sellingMethod = SellingMethod.PREPACK,
            minimumOrderQuantity = PRODUCT_MOQ,
            isNotForIndividualSale = true,
        )

        val groups = resolve(listOf(pack, loose), productView())

        assertThat(groups.map { it.title }).containsExactly("Blue", "Blue")
        assertThat(groups.map { it.minimumOrderQuantity }).containsExactly(PREPACK_MOQ, PRODUCT_MOQ)
        assertThat(groups[0].rows).containsExactly(pack)
        assertThat(groups[1].rows).containsExactly(loose)
    }

    @Test
    fun `leaves the minimum unset when neither the option nor the product carries one`() {
        val groups = resolve(listOf(row(styleName = "Blue")), productView())

        with(groups.single()) {
            assertThat(title).isEqualTo(sectionTitle)
            assertThat(minimumOrderQuantity).isNull()
        }
    }

    @Test
    fun `still emits a style group when the ordered quantity is below the per-style minimum`() {
        val groups = resolve(
            rows = listOf(
                row(styleName = "Blue", sellingMethod = PER_STYLE_MOQ, quantity = 2L),
                row(styleName = "Navy", sellingMethod = PER_STYLE_MOQ),
            ),
            productView = openSizingView(),
        )

        with(groups.first()) {
            assertThat(title).isEqualTo("Blue")
            assertThat(minimumOrderQuantity).isEqualTo(OPEN_SIZING_MOQ)
            assertThat(rows.single().quantity).isEqualTo(2L)
        }
    }

    @Test
    fun `emits style groups in first-seen order and sorts sizes within a style`() {
        val redXl = row(styleName = "Red", sellingMethod = PER_STYLE_MOQ, sizeSortIndex = 2)
        val blueXl = row(styleName = "Blue", sellingMethod = PER_STYLE_MOQ)
        val redXs = row(styleName = "Red", sellingMethod = PER_STYLE_MOQ, sizeSortIndex = 0)

        val groups = resolve(listOf(redXl, blueXl, redXs), openSizingView())

        assertThat(groups.map { it.title }).containsExactly("Red", "Blue")
        assertThat(groups[0].rows).containsExactly(redXs, redXl)
    }

    private fun openSizingView(): SuggestedOrdersProductView =
        productView(openSizingMinimumOrderQuantity = OPEN_SIZING_MOQ)

    /** Grouping reads only the product-level minimums; everything else comes off the rows. */
    private fun productView(
        openSizingMinimumOrderQuantity: Long? = null,
        productMinimumOrderQuantity: Long? = null,
    ): SuggestedOrdersProductView = SuggestedOrdersProductView(
        optionsByToken = mapOf(),
        prepacksByToken = mapOf(),
        productName = "Product",
        productImages = listOf(),
        openSizingMinimumOrderQuantity = openSizingMinimumOrderQuantity,
        productMinimumOrderQuantity = productMinimumOrderQuantity,
        allowsSalesWhenOutOfStock = false,
        hasCustomizations = false,
    )

    /** A pack carries the style name of the member the catalog built its fake option from. */
    private fun prepackRow(styleName: String): SuggestedOrderRow {
        val token = Token.generate<PREPACK>()
        return SuggestedOrderRow(
            listing = SuggestedOrdersProductView.Listing.Prepack(
                token = token,
                memberQuantities = mapOf(Token.generate<PRODUCT_OPTION>() to 1L),
                displayName = "$styleName 3-2-1; S-L",
                variationsLabel = "$styleName 3-2-1; S-L",
                styleName = styleName,
                wholesalePrice = null,
                retailPrice = null,
                images = listOf(),
                availableUnits = null,
                minimumOrderQuantity = PREPACK_MOQ,
                isPurchasable = true,
                preorderShippingWindow = null,
            ),
            quantity = 1L,
        )
    }

    private fun row(
        styleName: String?,
        sellingMethod: SellingMethod? = null,
        sizeSortIndex: Int = 0,
        minimumOrderQuantity: Long? = null,
        quantity: Long = 1L,
        isNotForIndividualSale: Boolean = false,
    ): SuggestedOrderRow {
        val token = Token.generate<PRODUCT_OPTION>()
        return SuggestedOrderRow(
            listing = SuggestedOrdersProductView.Listing.Option(
                token = token,
                displayName = styleName ?: token.id,
                variationsLabel = styleName ?: token.id,
                styleName = styleName,
                sizeSortIndex = sizeSortIndex,
                sellingMethod = sellingMethod,
                wholesalePrice = null,
                retailPrice = null,
                images = listOf(),
                availableUnits = null,
                minimumOrderQuantity = minimumOrderQuantity,
                caseSize = null,
                isPurchasable = true,
                isNotForIndividualSale = isNotForIndividualSale,
                preorderShippingWindow = null,
            ),
            quantity = quantity,
        )
    }
}
