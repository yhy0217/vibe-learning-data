package com.faire.layout_compiler.rendering

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.producers.BrandLocationLabelResolver
import com.faire.layout.ResponsiveValue
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.BrandInfoVisibility
import com.faire.layout.product_tiles.policy.ProductInfoArrangement
import com.faire.layout.product_tiles.policy.ProductLayoutPolicy
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout.product_tiles.policy.SectionPolicy
import com.faire.layout.product_tiles.presentation.BrandLocation
import com.faire.layout.product_tiles.presentation.ProductTileBrandData
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.localization.IntegerFormatter
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.proto.data.FaireMoney
import com.faire.proto.tiles.presentation.RenderableProductTileBrandInfoSection
import com.faire.proto.tiles.presentation.RenderableProductTileInfoLine
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test

private val CONTAINER_KEY = ContainerKey("Recommender")
private val OTHER_CONTAINER_KEY = ContainerKey("OtherRecommender")
private const val BRAND_TOKEN = "b_1"
private const val BRAND_NAME = "Sideline"
private const val REVIEW_COUNT = 1234L
private val LOCATION = BrandLocation(city = "Los Angeles", state = null, country = Country.USA)
private val MINIMUM_ORDER = FaireMoney(currency = "USD", amountCents = 10_000)
private val BRAND_NAME_PROTO = RenderableProductTileBrandInfoSection.BrandName(brandName = BRAND_NAME)

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class RenderableProductTileBrandInfoProducerTest {
    private val moneyFormatter = mockk<MoneyFormatter>()
    private val stringTranslator = mockk<StringTranslator>()
    private val integerFormatter = mockk<IntegerFormatter>()
    private val brandLocationLabelResolver = mockk<BrandLocationLabelResolver>()
    private val producer = RenderableProductTileBrandInfoProducer(
        moneyFormatter = moneyFormatter,
        stringTranslator = stringTranslator,
        integerFormatter = integerFormatter,
        brandLocationLabelResolver = brandLocationLabelResolver,
    )

    init {
        every {
            moneyFormatter.format(money = any(), showCurrencySymbol = true, showCents = MoneyFormatter.ShowCents.NEVER)
        } returns "$100"
        every {
            stringTranslator.get("layout.product_tile.brand_info.minimum_order", mapOf("minimumOrder" to "$100"))
        } returns "$100 min"
        every { integerFormatter.format(REVIEW_COUNT) } returns "1,234"
        every { integerFormatter.formatCompact(REVIEW_COUNT) } returns "1.2K"
        every { brandLocationLabelResolver.resolve(LOCATION) } returns "Los Angeles"
    }

    @Test
    fun `produces - default policy renders a standard section with rating and minimum order`() {
        val section = produceSingle(ProductTilePolicy())

        assertThat(section).isEqualTo(
            standardSection(
                rating = RenderableProductTileBrandInfoSection.Rating(average = "4.8"),
                minimumOrder = "$100 min",
            ),
        )
    }

    @Test
    fun `produces - compact product info arrangement renders a condensed section with the name only`() {
        val policy = ProductTilePolicy(
            layout = ProductLayoutPolicy(productInfoArrangement = ProductInfoArrangement.COMPACT),
        )

        val section = produceSingle(policy)

        assertThat(section?.variant).isEqualTo(
            RenderableProductTileBrandInfoSection.ResponsiveVariant(
                mobileAndAbove = RenderableProductTileBrandInfoSection.Variant(
                    condensed = RenderableProductTileBrandInfoSection.Variant.Condensed(name = BRAND_NAME_PROTO),
                ),
            ),
        )
    }

    @Test
    fun `produces - responsive arrangement sets each breakpoint and drops the inherited ones`() {
        val policy = ProductTilePolicy(
            layout = ProductLayoutPolicy(
                responsiveProductInfoArrangement = ResponsiveValue(
                    mobileAndAbove = ProductInfoArrangement.COMPACT,
                    tabletAndAbove = ProductInfoArrangement.COMPACT,
                    desktopAndAbove = ProductInfoArrangement.STANDARD,
                    xLargeAndAbove = ProductInfoArrangement.STANDARD_NAME_FIRST,
                ),
            ),
        )

        val variant = produceSingle(policy)?.variant

        assertThat(variant?.mobileAndAbove?.condensed).isNotNull()
        assertThat(variant?.tabletAndAbove).isNull()
        assertThat(variant?.desktopAndAbove?.standard).isNotNull()
        assertThat(variant?.xLargeAndAbove).isNull()
    }

    @Test
    fun `produces - hidden brand info renders no section for any tile`() {
        val policy = ProductTilePolicy(brandInfoVisibility = BrandInfoVisibility.HIDE)

        val result = produce(policy, tiles = listOf(tile("imp_1"), tile("imp_2")))

        assertThat(result.getValue(CONTAINER_KEY)).containsExactly(entry("imp_1", null), entry("imp_2", null))
    }

    @Test
    fun `produces - renders no section for a tile whose brand was not passed, such as on same-brand surfaces`() {
        val result = produce(ProductTilePolicy(), tiles = listOf(tile("imp_1"), tile("imp_2")), brands = listOf())

        assertThat(result.getValue(CONTAINER_KEY)).containsExactly(entry("imp_1", null), entry("imp_2", null))
    }

    @Test
    fun `produces - renders no section for a tile without a brand token`() {
        val result = produce(ProductTilePolicy(), tiles = listOf(ProductTileData(product = ProductTileData.Product(impressionId = "imp_1"))))

        assertThat(result.getValue(CONTAINER_KEY)).containsExactly(entry("imp_1", null))
    }

    @Test
    fun `produces - review count is included in full when the policy includes it`() {
        val section = produceSingle(ProductTilePolicy(includeBrandReviewCount = true))

        assertThat(section.standard()?.rating?.count).isEqualTo("1,234")
    }

    @Test
    fun `produces - review count uses the compact format when the policy asks for it`() {
        val policy = ProductTilePolicy(includeBrandReviewCount = true, useCompactBrandReviewCount = true)

        val section = produceSingle(policy)

        assertThat(section.standard()?.rating?.count).isEqualTo("1.2K")
    }

    @Test
    fun `produces - review count is omitted when the policy does not include it`() {
        val section = produceSingle(ProductTilePolicy(useCompactBrandReviewCount = true))

        assertThat(section.standard()?.rating).isEqualTo(RenderableProductTileBrandInfoSection.Rating(average = "4.8"))
        verify(exactly = 0) { integerFormatter.format(any<Long>()) }
        verify(exactly = 0) { integerFormatter.formatCompact(any<Long>()) }
    }

    @Test
    fun `produces - rating falls back to the product's brand rating when the brand has none`() {
        val section = produceSingle(ProductTilePolicy(), brand = brand(avgBrandReviewRating = null))

        assertThat(section.standard()?.rating?.average).isEqualTo("4.5")
    }

    @Test
    fun `produces - rating is omitted when the policy hides the brand rating`() {
        val section = produceSingle(
            ProductTilePolicy(includeBrandReviewCount = true, sections = SectionPolicy(showBrandRating = false)),
        )

        assertThat(section.standard()?.rating).isNull()
    }

    @Test
    fun `produces - minimum order is omitted when the policy hides it`() {
        val section = produceSingle(ProductTilePolicy(sections = SectionPolicy(showBrandMinimumOrder = false)))

        assertThat(section.standard()?.minimumOrder).isNull()
        verify(exactly = 0) { moneyFormatter.format(money = any(), showCurrencySymbol = any(), showCents = any()) }
    }

    @Test
    fun `produces - minimum order is omitted when the brand has none`() {
        val section = produceSingle(ProductTilePolicy(), brand = brand(minimumOrderAmount = null))

        assertThat(section.standard()?.minimumOrder).isNull()
    }

    @Test
    fun `produces - shows the based-in city info line when the policy asks for it`() {
        val section = produceSingle(ProductTilePolicy(sections = SectionPolicy(showBrandBasedInCity = true)))

        assertThat(section.standard()?.infoLines).containsExactly(RenderableProductTileInfoLine(text = "Los Angeles"))
    }

    @Test
    fun `produces - emits no info lines by default`() {
        val section = produceSingle(ProductTilePolicy())

        assertThat(section.standard()?.infoLines).isEmpty()
        verify(exactly = 0) { brandLocationLabelResolver.resolve(any()) }
    }

    @Test
    fun `produces - applies each container's own policy`() {
        val tiles = mapOf(CONTAINER_KEY to listOf(tile()), OTHER_CONTAINER_KEY to listOf(tile()))
        val containers = mapOf(
            CONTAINER_KEY to container(CONTAINER_KEY, ProductTilePolicy()),
            OTHER_CONTAINER_KEY to container(
                OTHER_CONTAINER_KEY,
                ProductTilePolicy(brandInfoVisibility = BrandInfoVisibility.HIDE),
            ),
        )

        val result = producer.produces(
            containers = containers,
            tiles = tiles,
            brandsByToken = brandsByToken(listOf(brand())),
        )

        assertThat(result.getValue(CONTAINER_KEY).getValue("imp_1")).isNotNull()
        assertThat(result.getValue(OTHER_CONTAINER_KEY).getValue("imp_1")).isNull()
    }

    private fun produceSingle(
        policy: ProductTilePolicy,
        brand: ProductTileBrandData = brand(),
    ): RenderableProductTileBrandInfoSection? {
        return produce(policy, tiles = listOf(tile()), brands = listOf(brand)).getValue(CONTAINER_KEY).getValue("imp_1")
    }

    private fun produce(
        policy: ProductTilePolicy,
        tiles: List<ProductTileData>,
        brands: List<ProductTileBrandData> = listOf(brand()),
    ): Map<ContainerKey, Map<String, RenderableProductTileBrandInfoSection?>> {
        return producer.produces(
            containers = mapOf(CONTAINER_KEY to container(CONTAINER_KEY, policy)),
            tiles = mapOf(CONTAINER_KEY to tiles),
            brandsByToken = brandsByToken(brands),
        )
    }

    private fun container(key: ContainerKey, policy: ProductTilePolicy): ProductTileContainerData {
        return ProductTileContainerData(
            containerKey = key,
            configuration = ContainerConfiguration(productTilePolicy = policy),
            productArea = ProductArea.PRODUCT_TILE,
            tiles = listOf(),
        )
    }

    private fun tile(impressionId: String = "imp_1"): ProductTileData {
        return ProductTileData(
            product = ProductTileData.Product(
                token = "p_1",
                impressionId = impressionId,
                brandToken = BRAND_TOKEN,
                avgBrandReviewRating = "4.5",
                brandReviewCount = REVIEW_COUNT,
            ),
        )
    }

    private fun brand(
        avgBrandReviewRating: String? = "4.8",
        minimumOrderAmount: FaireMoney? = MINIMUM_ORDER,
    ): ProductTileBrandData {
        return ProductTileBrandData(
            token = BRAND_TOKEN.toToken(),
            name = BRAND_NAME,
            location = LOCATION,
            minimumOrderAmount = minimumOrderAmount,
            avgBrandReviewRating = avgBrandReviewRating,
        )
    }

    private fun brandsByToken(brands: List<ProductTileBrandData>): Map<Token<BRAND>, ProductTileBrandData> {
        return brands.associateBy { it.token }
    }

    private fun standardSection(
        rating: RenderableProductTileBrandInfoSection.Rating?,
        minimumOrder: String?,
    ): RenderableProductTileBrandInfoSection {
        return RenderableProductTileBrandInfoSection(
            brandToken = BRAND_TOKEN,
            variant = RenderableProductTileBrandInfoSection.ResponsiveVariant(
                mobileAndAbove = RenderableProductTileBrandInfoSection.Variant(
                    standard = RenderableProductTileBrandInfoSection.Variant.Standard(
                        name = BRAND_NAME_PROTO,
                        rating = rating,
                        minimumOrder = minimumOrder,
                    ),
                ),
            ),
        )
    }
}

private fun RenderableProductTileBrandInfoSection?.standard(): RenderableProductTileBrandInfoSection.Variant.Standard? {
    return this?.variant?.mobileAndAbove?.standard
}
