package com.faire.pdp.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollectionItem
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductPrepackSettings
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.PREPACKS)
internal class PrepackSettingsOptionFilterTest {

    @Test
    fun `filters out draft-only options even when hasPrePacksAvailable is false`() {
        val product = createProduct(
            hasPrePacksAvailable = false,
            options = listOf(
                ProductOption(token = "po_1"),
                ProductOption(token = "po_2"),
            ),
            styleGroups = mapOf(
                "red" to Product.OptionTokenList(
                    optionTokens = listOf("po_1"),
                    sellingMethod = Product.SellingMethod.CASE,
                ),
                "blue" to Product.OptionTokenList(
                    optionTokens = listOf("po_2"),
                    sellingMethod = Product.SellingMethod.CASE,
                ),
            ),
        )
        val settings = ProductPrepackSettings(enableOpenSizingForUnpublishedPrePacks = false)

        val result = PrepackSettingsOptionFilter.apply(
            product = product,
            publishedPrepacks = listOf(),
            draftPrepacks = listOf(createPrepack("pc_draft", listOf("po_1"))),
            productPrepackSettings = settings,
        )

        assertThat(result.options.map { it.token }).containsExactly("po_2")
        assertThat(result.styleGroups.getValue("red").optionTokens).isEmpty()
        assertThat(result.styleGroups.getValue("blue").optionTokens).containsExactly("po_2")
    }

    @Test
    fun `returns product unchanged when no draft prepacks`() {
        val product = createProduct(hasPrePacksAvailable = true)
        val settings = ProductPrepackSettings(enableOpenSizingForUnpublishedPrePacks = false)

        val result = PrepackSettingsOptionFilter.apply(
            product = product,
            publishedPrepacks = listOf(createPrepack("pc_1", listOf("po_1"))),
            draftPrepacks = listOf(),
            productPrepackSettings = settings,
        )

        assertThat(result).isEqualTo(product)
    }

    @Test
    fun `returns product unchanged when all draft options also in published`() {
        val product = createProduct(hasPrePacksAvailable = true)
        val settings = ProductPrepackSettings(enableOpenSizingForUnpublishedPrePacks = false)

        val result = PrepackSettingsOptionFilter.apply(
            product = product,
            publishedPrepacks = listOf(createPrepack("pc_pub", listOf("po_1", "po_2"))),
            draftPrepacks = listOf(createPrepack("pc_draft", listOf("po_1"))),
            productPrepackSettings = settings,
        )

        assertThat(result).isEqualTo(product)
    }

    @Test
    fun `overrides selling method to PER_STYLE_MOQ when toggle ON`() {
        val product = createProduct(
            hasPrePacksAvailable = true,
            options = listOf(
                ProductOption(token = "po_1"),
                ProductOption(token = "po_2"),
            ),
            styleGroups = mapOf(
                "red" to Product.OptionTokenList(
                    optionTokens = listOf("po_1"),
                    sellingMethod = Product.SellingMethod.CASE,
                ),
                "blue" to Product.OptionTokenList(
                    optionTokens = listOf("po_2"),
                    sellingMethod = Product.SellingMethod.CASE,
                ),
            ),
        )
        val settings = ProductPrepackSettings(enableOpenSizingForUnpublishedPrePacks = true)

        val result = PrepackSettingsOptionFilter.apply(
            product = product,
            publishedPrepacks = listOf(),
            draftPrepacks = listOf(createPrepack("pc_draft", listOf("po_1"))),
            productPrepackSettings = settings,
        )

        assertThat(result.options).hasSize(2)
        assertThat(result.styleGroups.getValue("red").sellingMethod).isEqualTo(Product.SellingMethod.PER_STYLE_MOQ)
        assertThat(result.styleGroups.getValue("blue").sellingMethod).isEqualTo(Product.SellingMethod.CASE)
    }

    @Test
    fun `excludes only draft-only options and cleans up styleGroups when toggle OFF`() {
        val product = createProduct(
            hasPrePacksAvailable = true,
            options = listOf(
                ProductOption(token = "po_draft_only"),
                ProductOption(token = "po_regular_1"),
                ProductOption(token = "po_regular_2"),
            ),
            styleGroups = mapOf(
                "red" to Product.OptionTokenList(
                    optionTokens = listOf("po_draft_only"),
                    sellingMethod = Product.SellingMethod.CASE,
                ),
                "blue" to Product.OptionTokenList(
                    optionTokens = listOf("po_regular_1", "po_regular_2"),
                    sellingMethod = Product.SellingMethod.CASE,
                ),
            ),
        )
        val settings = ProductPrepackSettings(enableOpenSizingForUnpublishedPrePacks = false)

        val result = PrepackSettingsOptionFilter.apply(
            product = product,
            publishedPrepacks = listOf(),
            draftPrepacks = listOf(createPrepack("pc_draft", listOf("po_draft_only"))),
            productPrepackSettings = settings,
        )

        assertThat(result.options.map { it.token })
            .doesNotContain("po_draft_only")
            .containsExactly("po_regular_1", "po_regular_2")
        assertThat(result.styleGroups.getValue("red").optionTokens).isEmpty()
        assertThat(result.styleGroups.getValue("red").sellingMethod).isEqualTo(Product.SellingMethod.CASE)
        assertThat(result.styleGroups.getValue("blue").optionTokens)
            .containsExactly("po_regular_1", "po_regular_2")
        assertThat(result.styleGroups.getValue("blue").sellingMethod).isEqualTo(Product.SellingMethod.CASE)
    }

    @Test
    fun `excludes sizes whose only published prepack is sold out when toggle OFF`() {
        val product = createProduct(
            options = listOf(
                ProductOption(token = "po_1"),
                ProductOption(token = "po_2"),
                ProductOption(token = "pc_sold_out", state = Product.State.SALES_PAUSED),
            ),
            styleGroups = mapOf(
                "red" to Product.OptionTokenList(optionTokens = listOf("po_1", "po_2")),
            ),
        )
        val settings = ProductPrepackSettings(enableOpenSizingForUnpublishedPrePacks = false)

        val result = PrepackSettingsOptionFilter.apply(
            product = product,
            publishedPrepacks = listOf(createPrepack("pc_sold_out", listOf("po_1", "po_2"))),
            draftPrepacks = listOf(),
            productPrepackSettings = settings,
        )

        assertThat(result.options.map { it.token }).containsExactly("pc_sold_out")
        assertThat(result.styleGroups.getValue("red").optionTokens).isEmpty()
    }

    @Test
    fun `keeps sizes that are also in a sellable published prepack`() {
        val product = createProduct(
            options = listOf(
                ProductOption(token = "po_1"),
                ProductOption(token = "pc_sold_out", state = Product.State.SALES_PAUSED),
                ProductOption(token = "pc_for_sale", state = Product.State.FOR_SALE),
            ),
        )
        val settings = ProductPrepackSettings(enableOpenSizingForUnpublishedPrePacks = false)

        val result = PrepackSettingsOptionFilter.apply(
            product = product,
            publishedPrepacks = listOf(
                createPrepack("pc_sold_out", listOf("po_1")),
                createPrepack("pc_for_sale", listOf("po_1")),
            ),
            draftPrepacks = listOf(),
            productPrepackSettings = settings,
        )

        assertThat(result).isEqualTo(product)
    }

    @Test
    fun `moves sizes of a sold-out published prepack to open sizing when toggle ON`() {
        val product = createProduct(
            hasPrePacksAvailable = true,
            options = listOf(
                ProductOption(token = "po_1"),
                ProductOption(token = "pc_sold_out", state = Product.State.SALES_PAUSED),
            ),
            styleGroups = mapOf(
                "red" to Product.OptionTokenList(
                    optionTokens = listOf("po_1"),
                    sellingMethod = Product.SellingMethod.CASE,
                ),
            ),
        )
        val settings = ProductPrepackSettings(enableOpenSizingForUnpublishedPrePacks = true)

        val result = PrepackSettingsOptionFilter.apply(
            product = product,
            publishedPrepacks = listOf(createPrepack("pc_sold_out", listOf("po_1"))),
            draftPrepacks = listOf(),
            productPrepackSettings = settings,
        )

        assertThat(result.styleGroups.getValue("red").sellingMethod).isEqualTo(Product.SellingMethod.PER_STYLE_MOQ)
        assertThat(result.options.map { it.token }).containsExactly("po_1")
        assertThat(result.hasPrePacksAvailable).isFalse()
    }

    @Test
    fun `removes sold-out published prepacks but keeps sellable ones when toggle ON`() {
        val product = createProduct(
            hasPrePacksAvailable = true,
            options = listOf(
                ProductOption(token = "po_1"),
                ProductOption(token = "po_2"),
                ProductOption(token = "pc_sold_out", state = Product.State.SALES_PAUSED),
                ProductOption(token = "pc_for_sale", state = Product.State.FOR_SALE),
            ),
            styleGroups = mapOf(
                "red" to Product.OptionTokenList(
                    optionTokens = listOf("po_1", "po_2"),
                    sellingMethod = Product.SellingMethod.CASE,
                ),
            ),
        )
        val settings = ProductPrepackSettings(enableOpenSizingForUnpublishedPrePacks = true)

        val result = PrepackSettingsOptionFilter.apply(
            product = product,
            publishedPrepacks = listOf(
                createPrepack("pc_sold_out", listOf("po_1", "po_2")),
                createPrepack("pc_for_sale", listOf("po_1", "po_2")),
            ),
            draftPrepacks = listOf(),
            productPrepackSettings = settings,
        )

        assertThat(result.options.map { it.token }).containsExactly("po_1", "po_2", "pc_for_sale")
        assertThat(result.styleGroups.getValue("red").sellingMethod).isEqualTo(Product.SellingMethod.CASE)
        assertThat(result.hasPrePacksAvailable).isTrue()
    }

    @ParameterizedTest(name = "enableOpenSizingForUnpublishedPrePacks={0}")
    @ValueSource(booleans = [false, true])
    fun `applyToOptions keeps the options apply keeps`(enableOpenSizingForUnpublishedPrePacks: Boolean) {
        val product = createProduct(
            hasPrePacksAvailable = true,
            options = listOf(
                ProductOption(token = "po_1"),
                ProductOption(token = "po_2"),
                ProductOption(token = "po_draft_only"),
                ProductOption(token = "pc_sold_out", state = Product.State.SALES_PAUSED),
                ProductOption(token = "pc_for_sale", state = Product.State.FOR_SALE),
            ),
        )
        val publishedPrepacks = listOf(
            createPrepack("pc_sold_out", listOf("po_1")),
            createPrepack("pc_for_sale", listOf("po_2")),
        )
        val draftPrepacks = listOf(createPrepack("pc_draft", listOf("po_draft_only")))
        val settings = ProductPrepackSettings(
            enableOpenSizingForUnpublishedPrePacks = enableOpenSizingForUnpublishedPrePacks,
        )

        val options = PrepackSettingsOptionFilter.applyToOptions(
            options = product.options,
            publishedPrepacks = publishedPrepacks,
            draftPrepacks = draftPrepacks,
            productPrepackSettings = settings,
        )

        assertThat(options).isEqualTo(
            PrepackSettingsOptionFilter.apply(
                product = product,
                publishedPrepacks = publishedPrepacks,
                draftPrepacks = draftPrepacks,
                productPrepackSettings = settings,
            ).options,
        )
        assertThat(options.map { it.token }).isEqualTo(
            if (enableOpenSizingForUnpublishedPrePacks) {
                listOf("po_1", "po_2", "po_draft_only", "pc_for_sale")
            } else {
                listOf("po_2", "pc_sold_out", "pc_for_sale")
            },
        )
    }

    private fun createProduct(
        hasPrePacksAvailable: Boolean = false,
        options: List<ProductOption> = listOf(ProductOption(token = "po_1")),
        styleGroups: Map<String, Product.OptionTokenList> = mapOf(),
    ): Product {
        return Product(
            token = "p_test",
            hasPrePacksAvailable = hasPrePacksAvailable,
            options = options,
            styleGroups = styleGroups,
        )
    }

    private fun createPrepack(token: String, optionTokens: List<String>): ProductCollection {
        return ProductCollection(
            token = token,
            items = optionTokens.map { ProductCollectionItem(productOptionToken = it) },
        )
    }
}
