package com.faire.layout

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.proto.data.BrandTile
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FindSimilarProductsMetadata
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InsiderLabel
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.ProductWithBrandInfoTile
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Tile
import com.faire.proto.slate.foundations.Color
import com.faire.proto.tiles.presentation.RenderableProductTileTagsSection.ProductTileTag
import com.faire.settings.FulfilledByFaireSetting.ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val OTHER_SETTING = "OTHER_SETTING"

@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class TileExtensionsTest {
    private val findSimilarMetadata = FindSimilarProductsMetadata()
    private val insiderLabel = InsiderLabel(text = "Insider")
    private val faireSourceLabel = InformationMessage(text = "Faire Source")
    private val minimum = FaireMoney(amountCents = 100_00L, currency = "USD")
    private val insiderTag = ProductTileTag(
        body = "Free shipping",
        backgroundColor = ServerColor(slateColor = Color.PROGRAM_SURFACE_INSIDER_PRIMARY),
    )
    private val faireSourceTag = ProductTileTag(
        body = "Faire Source",
        backgroundColor = ServerColor(slateColor = Color.PROGRAM_SURFACE_FAIRE_SOURCE_PRIMARY),
    )
    private val brandPromoTag = ProductTileTag(body = "15% off")

    @Test
    fun `withRootImpressionId backfills the root impression id when metadata has none`() {
        val tile = ProductTileData(findSimilarProductsMetadata = ProductTileData.FindSimilarProductsMetadata())

        val result = tile.withRootImpressionId("root")

        assertThat(result.findSimilarProductsMetadata?.rootImpressionId).isEqualTo("root")
    }

    @Test
    fun `withRootImpressionId keeps an existing root impression id`() {
        val tile = ProductTileData(
            findSimilarProductsMetadata = ProductTileData.FindSimilarProductsMetadata(rootImpressionId = "existing"),
        )

        val result = tile.withRootImpressionId("root")

        assertThat(result).isEqualTo(tile)
    }

    @Test
    fun `withRootImpressionId leaves a tile without find similar metadata unchanged`() {
        val tile = ProductTileData()

        assertThat(tile.withRootImpressionId("root")).isEqualTo(tile)
        assertThat(tile.withRootImpressionId(null)).isEqualTo(tile)
    }

    @Test
    fun `withoutFindSimilarProductsMetadata clears metadata on lean product tile`() {
        val leanProductTile = LeanProductTile(findSimilarProductsMetadata = findSimilarMetadata)

        val result = leanProductTile.withoutFindSimilarProductsMetadata()

        assertThat(result.findSimilarProductsMetadata).isNull()
    }

    @Test
    fun `withoutFindSimilarProductsMetadata returns same lean product tile instance when metadata absent`() {
        val leanProductTile = LeanProductTile()

        assertThat(leanProductTile.withoutFindSimilarProductsMetadata()).isSameAs(leanProductTile)
    }

    @Test
    fun `withoutFindSimilarProductsMetadata strips metadata from productWithBrandInfoTile product`() {
        val tile = Tile(
            productWithBrandInfoTile = ProductWithBrandInfoTile(
                product = LeanProductTile(findSimilarProductsMetadata = findSimilarMetadata),
            ),
        )

        val result = tile.withoutFindSimilarProductsMetadata()

        assertThat(result.productWithBrandInfoTile?.product?.findSimilarProductsMetadata).isNull()
    }

    @Test
    fun `withoutFindSimilarProductsMetadata strips metadata from productTile product`() {
        val tile = Tile(
            productTile = Tile.SduiProductTile(
                product = LeanProductTile(findSimilarProductsMetadata = findSimilarMetadata),
            ),
        )

        val result = tile.withoutFindSimilarProductsMetadata()

        assertThat(result.productTile?.product?.findSimilarProductsMetadata).isNull()
    }

    @Test
    fun `withoutFindSimilarProductsMetadata returns same instance when tile is neither product variant`() {
        val tile = Tile(brandTile = Tile.SduiBrandTile())

        assertThat(tile.withoutFindSimilarProductsMetadata()).isSameAs(tile)
    }

    @Test
    fun `withoutInsiderLabel strips insiderLabel from productWithBrandInfoTile brand`() {
        val tile = Tile(
            productWithBrandInfoTile = ProductWithBrandInfoTile(
                brand = BrandTile(insiderLabel = insiderLabel),
            ),
        )

        val result = tile.withoutInsiderLabel()

        assertThat(result.productWithBrandInfoTile?.brand?.insiderLabel).isNull()
    }

    @Test
    fun `withoutInsiderLabel strips insiderLabel from productTile brandInfo`() {
        val tile = Tile(
            productTile = Tile.SduiProductTile(
                brandInfo = BrandTile(insiderLabel = insiderLabel),
            ),
        )

        val result = tile.withoutInsiderLabel()

        assertThat(result.productTile?.brandInfo?.insiderLabel).isNull()
    }

    @Test
    fun `withoutInsiderLabel strips insiderLabel from brandTile brand`() {
        val tile = Tile(
            brandTile = Tile.SduiBrandTile(
                brand = BrandTile(insiderLabel = insiderLabel),
            ),
        )

        val result = tile.withoutInsiderLabel()

        assertThat(result.brandTile?.brand?.insiderLabel).isNull()
    }

    @Test
    fun `withoutInsiderLabel strips insider program tag from productWithBrandInfoTile product`() {
        val tile = Tile(
            productWithBrandInfoTile = ProductWithBrandInfoTile(
                brand = BrandTile(insiderLabel = insiderLabel),
                product = LeanProductTile(tags = listOf(insiderTag, faireSourceTag, brandPromoTag)),
            ),
        )

        val result = tile.withoutInsiderLabel()

        assertThat(result.productWithBrandInfoTile?.brand?.insiderLabel).isNull()
        assertThat(result.productWithBrandInfoTile?.product?.tags).containsExactly(faireSourceTag, brandPromoTag)
    }

    @Test
    fun `withoutInsiderLabel strips insider program tag from productTile product even without a legacy insiderLabel`() {
        val tile = Tile(
            productTile = Tile.SduiProductTile(
                product = LeanProductTile(tags = listOf(insiderTag)),
            ),
        )

        val result = tile.withoutInsiderLabel()

        assertThat(result.productTile?.product?.tags).isEmpty()
    }

    @Test
    fun `withoutInsiderLabel returns same instance when brandTile brand has no insiderLabel`() {
        val tile = Tile(brandTile = Tile.SduiBrandTile(brand = BrandTile()))

        assertThat(tile.withoutInsiderLabel()).isSameAs(tile)
    }

    @Test
    fun `withoutInsiderLabel returns same instance when tile has no recognized variant`() {
        val tile = Tile()

        assertThat(tile.withoutInsiderLabel()).isSameAs(tile)
    }

    @Test
    fun `withoutFaireSourceLabel strips faireSourceLabel from productWithBrandInfoTile brand`() {
        val tile = Tile(
            productWithBrandInfoTile = ProductWithBrandInfoTile(
                brand = BrandTile(faireSourceLabel = faireSourceLabel),
            ),
        )

        val result = tile.withoutFaireSourceLabel()

        assertThat(result.productWithBrandInfoTile?.brand?.faireSourceLabel).isNull()
    }

    @Test
    fun `withoutFaireSourceLabel strips faireSourceLabel from productTile brandInfo`() {
        val tile = Tile(
            productTile = Tile.SduiProductTile(
                brandInfo = BrandTile(faireSourceLabel = faireSourceLabel),
            ),
        )

        val result = tile.withoutFaireSourceLabel()

        assertThat(result.productTile?.brandInfo?.faireSourceLabel).isNull()
    }

    @Test
    fun `withoutFaireSourceLabel strips faireSourceLabel from brandTile brand`() {
        val tile = Tile(
            brandTile = Tile.SduiBrandTile(
                brand = BrandTile(faireSourceLabel = faireSourceLabel),
            ),
        )

        val result = tile.withoutFaireSourceLabel()

        assertThat(result.brandTile?.brand?.faireSourceLabel).isNull()
    }

    @Test
    fun `withoutFaireSourceLabel strips faire source program tag from productWithBrandInfoTile product`() {
        val tile = Tile(
            productWithBrandInfoTile = ProductWithBrandInfoTile(
                brand = BrandTile(faireSourceLabel = faireSourceLabel),
                product = LeanProductTile(tags = listOf(insiderTag, faireSourceTag, brandPromoTag)),
            ),
        )

        val result = tile.withoutFaireSourceLabel()

        assertThat(result.productWithBrandInfoTile?.brand?.faireSourceLabel).isNull()
        assertThat(result.productWithBrandInfoTile?.product?.tags).containsExactly(insiderTag, brandPromoTag)
    }

    @Test
    fun `withoutFaireSourceLabel strips faire source program tag from productTile product even without a legacy faireSourceLabel`() {
        val tile = Tile(
            productTile = Tile.SduiProductTile(
                product = LeanProductTile(tags = listOf(faireSourceTag)),
            ),
        )

        val result = tile.withoutFaireSourceLabel()

        assertThat(result.productTile?.product?.tags).isEmpty()
    }

    @Test
    fun `withoutFaireSourceLabel returns same instance when brandTile brand has no faireSourceLabel`() {
        val tile = Tile(brandTile = Tile.SduiBrandTile(brand = BrandTile()))

        assertThat(tile.withoutFaireSourceLabel()).isSameAs(tile)
    }

    @Test
    fun `withoutFaireSourceLabel returns same instance when tile has no recognized variant`() {
        val tile = Tile()

        assertThat(tile.withoutFaireSourceLabel()).isSameAs(tile)
    }

    @Test
    fun `withoutMinimumOrderAmount clears the minimum and its assignment on a productWithBrandInfoTile`() {
        val tile = Tile(
            productWithBrandInfoTile = ProductWithBrandInfoTile(
                brand = brandWithMinimum(),
                product = productAssigningSharedMinimum(),
            ),
        )

        val result = tile.withoutMinimumOrderAmount()

        with(result.productWithBrandInfoTile!!) {
            assertThat(brand!!.minimumOrderAmount).isNull()
            assertThat(brand!!.minimumOrderAmountCents).isNull()
            assertThat(product!!.settingsToAssignOnView).containsExactly(OTHER_SETTING)
        }
    }

    @Test
    fun `withoutMinimumOrderAmount clears the minimum and its assignment on a productTile`() {
        val tile = Tile(
            productTile = Tile.SduiProductTile(
                brandInfo = brandWithMinimum(),
                product = productAssigningSharedMinimum(),
            ),
        )

        val result = tile.withoutMinimumOrderAmount()

        with(result.productTile!!) {
            assertThat(brandInfo!!.minimumOrderAmount).isNull()
            assertThat(brandInfo!!.minimumOrderAmountCents).isNull()
            assertThat(product!!.settingsToAssignOnView).containsExactly(OTHER_SETTING)
        }
    }

    @Test
    fun `withoutMinimumOrderAmount clears the minimum on a brandTile brand`() {
        val tile = Tile(
            brandTile = Tile.SduiBrandTile(
                brand = brandWithMinimum(),
            ),
        )

        val result = tile.withoutMinimumOrderAmount()

        with(result.brandTile!!.brand!!) {
            assertThat(minimumOrderAmount).isNull()
            assertThat(minimumOrderAmountCents).isNull()
        }
    }

    private fun brandWithMinimum(): BrandTile {
        return BrandTile(
            minimumOrderAmount = minimum,
            minimumOrderAmountCents = minimum.amountCents,
        )
    }

    private fun productAssigningSharedMinimum(): LeanProductTile {
        return LeanProductTile(
            settingsToAssignOnView = listOf(ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112.name, OTHER_SETTING),
        )
    }
}
