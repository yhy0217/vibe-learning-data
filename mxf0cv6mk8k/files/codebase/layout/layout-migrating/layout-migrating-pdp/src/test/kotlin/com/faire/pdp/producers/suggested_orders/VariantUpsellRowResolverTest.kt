package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersProductView.Listing
import com.faire.pdp.producers.suggested_orders.VariantUpsellRanking.RankedOption
import com.faire.pdp.producers.suggested_orders.VariantUpsellRanking.RankedStyle
import com.faire.proto.data.Product.SellingMethod
import com.faire.proto.data.Product.SellingMethod.PER_STYLE_MOQ
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class VariantUpsellRowResolverTest {
    @Test
    fun `suggests the top 2 colors at their minimum`() {
        val black = option(styleName = "Black", minimumOrderQuantity = 3L)
        val navy = option(styleName = "Navy", minimumOrderQuantity = 3L)
        val red = option(styleName = "Red", minimumOrderQuantity = 3L)

        val rows = VariantUpsellRowResolver.rowsFor(
            ranking = ranking(mapOf(black to 9L), mapOf(navy to 7L), mapOf(red to 2L)),
            productView = productView(black, navy, red),
            retailerCartQuantities = null,
        )

        assertThat(rows).containsExactly(row(black, quantity = 3L), row(navy, quantity = 3L))
    }

    @Test
    fun `skips a color that is not for sale and suggests the next most popular`() {
        val black = option(styleName = "Black", isPurchasable = false)
        val navy = option(styleName = "Navy", availableUnits = 0L)
        val red = option(styleName = "Red")
        val green = option(styleName = "Green")

        val rows = VariantUpsellRowResolver.rowsFor(
            ranking = ranking(mapOf(black to 9L), mapOf(navy to 7L), mapOf(red to 5L), mapOf(green to 2L)),
            productView = productView(black, navy, red, green),
            retailerCartQuantities = null,
        )

        assertThat(rows).containsExactly(row(red, quantity = 1L), row(green, quantity = 1L))
    }

    @Test
    fun `skips a color whose stock cannot cover its minimum`() {
        val black = option(styleName = "Black", minimumOrderQuantity = 3L, availableUnits = 2L)
        val navy = option(styleName = "Navy", minimumOrderQuantity = 3L)
        val red = option(styleName = "Red", minimumOrderQuantity = 3L)

        val rows = VariantUpsellRowResolver.rowsFor(
            ranking = ranking(mapOf(black to 9L), mapOf(navy to 7L), mapOf(red to 2L)),
            productView = productView(black, navy, red),
            retailerCartQuantities = null,
        )

        assertThat(rows).containsExactly(row(navy, quantity = 3L), row(red, quantity = 3L))
    }

    @Test
    fun `skips a size whose remaining stock is already in the retailer's cart`() {
        val small = option(sizeSortIndex = 0, availableUnits = 2L)
        val medium = option(sizeSortIndex = 1)
        val large = option(sizeSortIndex = 2)

        val rows = VariantUpsellRowResolver.rowsFor(
            ranking = ranking(mapOf(small to 9L, medium to 7L, large to 2L), sizeCount = 2),
            productView = productView(small, medium, large),
            retailerCartQuantities = cartQuantities(small to 2L),
        )

        assertThat(rows).containsExactly(row(medium, quantity = 1L), row(large, quantity = 1L))
    }

    @Test
    fun `skips a cased color when the stock left after the retailer's cart is less than a case`() {
        val black = option(styleName = "Black", caseSize = 4L, availableUnits = 8L)
        val navy = option(styleName = "Navy", caseSize = 4L)
        val red = option(styleName = "Red", caseSize = 4L)

        val rows = VariantUpsellRowResolver.rowsFor(
            ranking = ranking(mapOf(black to 9L), mapOf(navy to 7L), mapOf(red to 2L)),
            productView = productView(black, navy, red),
            retailerCartQuantities = cartQuantities(black to 5L),
        )

        assertThat(rows).containsExactly(row(navy, quantity = 4L), row(red, quantity = 4L))
    }

    @Test
    fun `suggests a color the retailer has in their cart while stock is left to add`() {
        val black = option(styleName = "Black", availableUnits = 3L)
        val navy = option(styleName = "Navy", availableUnits = 3L)
        val red = option(styleName = "Red")

        val rows = VariantUpsellRowResolver.rowsFor(
            ranking = ranking(mapOf(black to 9L), mapOf(navy to 7L), mapOf(red to 2L)),
            productView = productView(black, navy, red),
            retailerCartQuantities = cartQuantities(black to 2L),
        )

        assertThat(rows).containsExactly(row(black, quantity = 1L), row(navy, quantity = 1L))
    }

    @Test
    fun `suggests an out of stock color when the brand sells past its stock`() {
        val black = option(styleName = "Black", availableUnits = 0L)
        val navy = option(styleName = "Navy")

        val rows = VariantUpsellRowResolver.rowsFor(
            ranking = ranking(mapOf(black to 9L), mapOf(navy to 7L)),
            productView = productView(black, navy, allowsSalesWhenOutOfStock = true),
            retailerCartQuantities = null,
        )

        assertThat(rows).containsExactly(row(black, quantity = 1L), row(navy, quantity = 1L))
    }

    @Test
    fun `skips options that are no longer on the product`() {
        val black = option(styleName = "Black")
        val navy = option(styleName = "Navy")
        val red = option(styleName = "Red")

        val rows = VariantUpsellRowResolver.rowsFor(
            ranking = ranking(mapOf(black to 9L), mapOf(navy to 7L), mapOf(red to 2L)),
            productView = productView(navy, red),
            retailerCartQuantities = null,
        )

        assertThat(rows).containsExactly(row(navy, quantity = 1L), row(red, quantity = 1L))
    }

    @Test
    fun `suggests the most popular sizes of a size-only product in size order`() {
        val small = option(sizeSortIndex = 0)
        val medium = option(sizeSortIndex = 1)
        val large = option(sizeSortIndex = 2)

        val rows = VariantUpsellRowResolver.rowsFor(
            ranking = ranking(mapOf(large to 9L, small to 7L, medium to 2L), sizeCount = 2),
            productView = productView(small, medium, large, productMinimumOrderQuantity = 2L),
            retailerCartQuantities = null,
        )

        assertThat(rows).containsExactly(row(small, quantity = 2L), row(large, quantity = 2L))
    }

    @Test
    fun `suggests the top 2 colors each in the most popular sizes`() {
        val blackSmall = option(styleName = "Black", sizeSortIndex = 0)
        val blackMedium = option(styleName = "Black", sizeSortIndex = 1)
        val blackLarge = option(styleName = "Black", sizeSortIndex = 2)
        val navySmall = option(styleName = "Navy", sizeSortIndex = 0)
        val navyMedium = option(styleName = "Navy", sizeSortIndex = 1)
        val redSmall = option(styleName = "Red", sizeSortIndex = 0)

        val rows = VariantUpsellRowResolver.rowsFor(
            ranking = ranking(
                mapOf(blackMedium to 9L, blackSmall to 4L, blackLarge to 1L),
                mapOf(navyMedium to 6L, navySmall to 3L),
                mapOf(redSmall to 1L),
                sizeCount = 2,
            ),
            productView = productView(blackSmall, blackMedium, blackLarge, navySmall, navyMedium, redSmall),
            retailerCartQuantities = null,
        )

        assertThat(rows).containsExactly(
            row(blackSmall, quantity = 1L),
            row(blackMedium, quantity = 1L),
            row(navySmall, quantity = 1L),
            row(navyMedium, quantity = 1L),
        )
    }

    @Test
    fun `lists only the suggested sizes for apparel and footwear`() {
        val small = option(sizeSortIndex = 0)
        val medium = option(sizeSortIndex = 1)
        val large = option(sizeSortIndex = 2)
        val extraLarge = option(sizeSortIndex = 3, isPurchasable = false)

        val rows = VariantUpsellRowResolver.rowsFor(
            ranking = ranking(mapOf(medium to 9L, large to 4L), sizeCount = 2, showAllSizes = true),
            productView = productView(small, medium, large, extraLarge),
            retailerCartQuantities = null,
        )

        assertThat(rows).containsExactly(
            row(medium, quantity = 1L),
            row(large, quantity = 1L),
        )
    }

    @Test
    fun `splits the style minimum across the suggested sizes for open sizing`() {
        val small = option(sizeSortIndex = 0, sellingMethod = PER_STYLE_MOQ)
        val medium = option(sizeSortIndex = 1, sellingMethod = PER_STYLE_MOQ)
        val large = option(sizeSortIndex = 2, sellingMethod = PER_STYLE_MOQ)

        val rows = VariantUpsellRowResolver.rowsFor(
            ranking = ranking(mapOf(medium to 9L, large to 4L, small to 2L), sizeCount = 3),
            productView = productView(small, medium, large, openSizingMinimumOrderQuantity = 8L),
            retailerCartQuantities = null,
        )

        assertThat(rows).containsExactly(
            row(small, quantity = 2L),
            row(medium, quantity = 3L),
            row(large, quantity = 3L),
        )
    }

    @Test
    fun `suggests each top color as its most ordered prepack that is for sale`() {
        val blackPack = prepack(styleName = "Black")
        val blackSmallPack = prepack(styleName = "Black", isPurchasable = false)
        val navyPack = prepack(styleName = "Navy")

        val rows = VariantUpsellRowResolver.rowsFor(
            ranking = ranking(mapOf(blackSmallPack to 9L, blackPack to 5L), mapOf(navyPack to 4L)),
            productView = productView(prepacks = listOf(blackPack, blackSmallPack, navyPack)),
            retailerCartQuantities = null,
        )

        assertThat(rows).containsExactly(row(blackPack, quantity = 1L), row(navyPack, quantity = 1L))
    }

    @Test
    fun `suggests each top color as its most ordered listing when prepacks and options are both sold`() {
        val blackPack = prepack(styleName = "Black")
        val blackLoose = option(styleName = "Black", minimumOrderQuantity = 2L)
        val navyLoose = option(styleName = "Navy", minimumOrderQuantity = 2L)
        val navyPack = prepack(styleName = "Navy")

        val rows = VariantUpsellRowResolver.rowsFor(
            ranking = ranking(mapOf(blackPack to 9L, blackLoose to 4L), mapOf(navyLoose to 6L, navyPack to 3L)),
            productView = productView(blackLoose, navyLoose, prepacks = listOf(blackPack, navyPack)),
            retailerCartQuantities = null,
        )

        assertThat(rows).containsExactly(row(blackPack, quantity = 1L), row(navyLoose, quantity = 2L))
    }

    @Test
    fun `suggests a cased color at its minimum rounded up to whole cases`() {
        val black = option(styleName = "Black", minimumOrderQuantity = 6L, caseSize = 4L)
        val navy = option(styleName = "Navy", minimumOrderQuantity = 6L, caseSize = 4L)

        val rows = VariantUpsellRowResolver.rowsFor(
            ranking = ranking(mapOf(black to 9L), mapOf(navy to 4L)),
            productView = productView(black, navy),
            retailerCartQuantities = null,
        )

        assertThat(rows).containsExactly(row(black, quantity = 8L), row(navy, quantity = 8L))
    }

    @Test
    fun `suggests nothing for a size count of 0`() {
        val small = option(sizeSortIndex = 0)
        val medium = option(sizeSortIndex = 1)

        val rows = VariantUpsellRowResolver.rowsFor(
            ranking = ranking(mapOf(small to 9L, medium to 4L), sizeCount = 0, showAllSizes = true),
            productView = productView(small, medium),
            retailerCartQuantities = null,
        )

        assertThat(rows).isNull()
    }

    @Test
    fun `suggests nothing when fewer than 2 sizes are left`() {
        val small = option(sizeSortIndex = 0)
        val medium = option(sizeSortIndex = 1, isPurchasable = false)

        val rows = VariantUpsellRowResolver.rowsFor(
            ranking = ranking(mapOf(small to 9L, medium to 4L), sizeCount = 2),
            productView = productView(small, medium),
            retailerCartQuantities = null,
        )

        assertThat(rows).isNull()
    }

    @Test
    fun `suggests nothing when fewer than 2 colors are left`() {
        val blackSmall = option(styleName = "Black", sizeSortIndex = 0)
        val blackMedium = option(styleName = "Black", sizeSortIndex = 1)
        val navySmall = option(styleName = "Navy", sizeSortIndex = 0, isPurchasable = false)

        val rows = VariantUpsellRowResolver.rowsFor(
            ranking = ranking(mapOf(blackSmall to 9L, blackMedium to 4L), mapOf(navySmall to 2L), sizeCount = 2),
            productView = productView(blackSmall, blackMedium, navySmall),
            retailerCartQuantities = null,
        )

        assertThat(rows).isNull()
    }

    @Test
    fun `skips an open sizing color whose stock cannot cover the style minimum`() {
        val blackSmall = option(styleName = "Black", sizeSortIndex = 0, sellingMethod = PER_STYLE_MOQ)
        val blackMedium = option(styleName = "Black", sizeSortIndex = 1, sellingMethod = PER_STYLE_MOQ)
        val navySmall = option(
            styleName = "Navy",
            sizeSortIndex = 0,
            sellingMethod = PER_STYLE_MOQ,
            availableUnits = 2L,
        )
        val navyMedium = option(
            styleName = "Navy",
            sizeSortIndex = 1,
            sellingMethod = PER_STYLE_MOQ,
            availableUnits = 2L,
        )
        val redSmall = option(styleName = "Red", sizeSortIndex = 0, sellingMethod = PER_STYLE_MOQ)
        val redMedium = option(styleName = "Red", sizeSortIndex = 1, sellingMethod = PER_STYLE_MOQ)

        val rows = VariantUpsellRowResolver.rowsFor(
            ranking = ranking(
                mapOf(blackSmall to 9L, blackMedium to 8L),
                mapOf(navySmall to 7L, navyMedium to 6L),
                mapOf(redSmall to 5L, redMedium to 4L),
                sizeCount = 2,
            ),
            productView = productView(
                blackSmall,
                blackMedium,
                navySmall,
                navyMedium,
                redSmall,
                redMedium,
                openSizingMinimumOrderQuantity = 8L,
            ),
            retailerCartQuantities = null,
        )

        assertThat(rows).containsExactly(
            row(blackSmall, quantity = 4L),
            row(blackMedium, quantity = 4L),
            row(redSmall, quantity = 4L),
            row(redMedium, quantity = 4L),
        )
    }

    private fun ranking(
        vararg styles: Map<out Listing, Long>,
        sizeCount: Int? = null,
        showAllSizes: Boolean = false,
    ): VariantUpsellRanking {
        return VariantUpsellRanking(
            sizeCount = sizeCount,
            showAllSizes = showAllSizes,
            styles = styles.map { options ->
                RankedStyle(
                    score = options.values.first(),
                    options = options.map { (listing, score) -> rankedOption(listing, score) },
                )
            },
        )
    }

    private fun rankedOption(listing: Listing, score: Long): RankedOption {
        val token = when (listing) {
            is Listing.Option -> listing.token
            is Listing.Prepack -> listing.token
        }
        return RankedOption(token = token, score = score)
    }

    private fun productView(
        vararg options: Listing.Option,
        prepacks: List<Listing.Prepack> = listOf(),
        openSizingMinimumOrderQuantity: Long? = null,
        productMinimumOrderQuantity: Long? = null,
        allowsSalesWhenOutOfStock: Boolean = false,
    ): SuggestedOrdersProductView {
        return SuggestedOrdersProductView(
            optionsByToken = options.associateBy { it.token },
            prepacksByToken = prepacks.associateBy { it.token },
            productName = "Heavy Hightide Short",
            productImages = listOf(),
            openSizingMinimumOrderQuantity = openSizingMinimumOrderQuantity,
            productMinimumOrderQuantity = productMinimumOrderQuantity,
            allowsSalesWhenOutOfStock = allowsSalesWhenOutOfStock,
            hasCustomizations = false,
        )
    }

    private fun option(
        styleName: String? = null,
        sizeSortIndex: Int = Int.MAX_VALUE,
        sellingMethod: SellingMethod? = null,
        minimumOrderQuantity: Long? = null,
        caseSize: Long? = null,
        availableUnits: Long? = null,
        isPurchasable: Boolean = true,
    ): Listing.Option {
        return Listing.Option(
            token = Token.generate<PRODUCT_OPTION>(),
            displayName = "",
            variationsLabel = "",
            styleName = styleName,
            sizeSortIndex = sizeSortIndex,
            sellingMethod = sellingMethod,
            wholesalePrice = null,
            retailPrice = null,
            images = listOf(),
            availableUnits = availableUnits,
            minimumOrderQuantity = minimumOrderQuantity,
            caseSize = caseSize,
            isPurchasable = isPurchasable,
            isNotForIndividualSale = false,
            preorderShippingWindow = null,
        )
    }

    private fun prepack(styleName: String, isPurchasable: Boolean = true): Listing.Prepack {
        return Listing.Prepack(
            token = Token.generate<PREPACK>(),
            memberQuantities = mapOf(Token.generate<PRODUCT_OPTION>() to 2L),
            displayName = "",
            variationsLabel = "",
            styleName = styleName,
            wholesalePrice = null,
            retailPrice = null,
            images = listOf(),
            availableUnits = null,
            minimumOrderQuantity = 1L,
            isPurchasable = isPurchasable,
            preorderShippingWindow = null,
        )
    }

    private fun cartQuantities(vararg quantities: Pair<Listing.Option, Long>): RetailerCartQuantities {
        return RetailerCartQuantities(
            quantityByProductOptionToken = quantities.associate { (option, quantity) -> option.token to quantity },
        )
    }

    private fun row(listing: Listing, quantity: Long): SuggestedOrderRow {
        return SuggestedOrderRow(listing = listing, quantity = quantity)
    }
}
