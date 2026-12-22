package com.faire.product_detail_page.producers

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.pdp.PdpSetting.ENABLE_PDP_OPTION_FILTERING_FOR_PREPACKS_260310
import com.faire.prepack.PrePackSummary
import com.faire.prepack.PrePackUtils
import com.faire.product.AutoCapitalization
import com.faire.product_detail_page.ProductPageOptionsResolver
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollectionItem
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOrderabilityCounts
import com.faire.proto.data.ProductPrepackSettings
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationMap.Entry.VariationDisplayType
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.UserTranslatedString
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PRODUCT_TOKEN = "p_1"
private const val BRAND_TOKEN = "b_1"
private const val IMMEDIATE_OPTION = "po_immediate"
private const val PREORDER_OPTION = "po_preorder"
private const val PREPACK_COLLECTION = "pc_valid"
private const val ORPHANED_COLLECTION = "pc_orphaned"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class EnhancedProductProducerTest {
    // Relaxed because `enhanceProductWithFakeOptions` defaults `inventoryQuantities` through a private
    // inventory lookup that the default-argument bridge evaluates before the stubbed call is reached.
    private val prePackUtils = mockk<PrePackUtils>(relaxed = true)
    private val prepackSummaryFactory = mockk<PrePackSummary.Factory>()
    private val settings = mockk<Settings>()

    private val producer = EnhancedProductProducer(
        productPageOptionsResolver = ProductPageOptionsResolver(
            prePackUtils = prePackUtils,
            prepackSummaryFactory = prepackSummaryFactory,
            settings = settings,
        ),
    )

    private val sessionData = mockk<RetailerSessionData>(relaxed = true)

    private val emptyPrepacksData = PrepacksProducer.PrepacksData(
        publishedPrepacks = listOf(),
        draftPrepacks = listOf(),
    )
    private val openSizingDisabled = ProductPrepackSettings(enableOpenSizingForUnpublishedPrePacks = false)

    @BeforeEach
    fun setUp() {
        every { settings.get(ENABLE_PDP_OPTION_FILTERING_FOR_PREPACKS_260310) } returns true
        every { sessionData.isBrand } returns false
        every { sessionData.isAdmin } returns false
        every { sessionData.isMakerEditor } returns false

        // Mirrors PrePackUtils: one extra PRE_PACK option per prepack summary it is handed, so which prepacks
        // reached it is observable in the produced product instead of needing a MockK verification.
        every {
            prePackUtils.enhanceProductWithFakeOptions(
                product = any(),
                prePacks = any(),
                includeBackordered = any(),
                includeSalesPaused = any(),
                includeInactiveProducts = any(),
                includeNotForIndividualSaleOptions = false,
                mergePrePacksIntoOptions = any(),
                inventoryQuantities = any(),
            )
        } answers {
            val product = firstArg<Product>()
            val prePacks = secondArg<List<PrePackSummary>>()
            product.copy(
                hasPrePacksAvailable = prePacks.isNotEmpty(),
                options = product.options + prePacks.map { prePack ->
                    ProductOption(
                        token = prePack.token.id,
                        productToken = prePack.productToken.id,
                        type = ProductOption.Type.PRE_PACK,
                        state = Product.State.FOR_SALE,
                        lifecycleState = Product.LifecycleState.PUBLISHED,
                    )
                },
            )
        }

        every {
            prepackSummaryFactory.create(
                token = any(),
                state = any(),
                productToken = any(),
                createdAt = any(),
                updatedAt = any(),
                name = any(),
                description = any(),
                items = any(),
                product = any(),
            )
        } answers {
            val prepackToken = arg<Token<PREPACK>>(0)
            val summaryProductToken = arg<Token<PRODUCT>>(2)
            mockk {
                every { token } returns prepackToken
                every { productToken } returns summaryProductToken
            }
        }
    }

    @Test
    fun `converts the replicated LayoutProduct into the monolith Product the shared helpers expect`() {
        val result = produce()

        with(result.product) {
            assertThat(token).isEqualTo(PRODUCT_TOKEN)
            assertThat(brandToken).isEqualTo(BRAND_TOKEN)
            assertThat(options.map { it.token }).containsExactly(IMMEDIATE_OPTION, PREORDER_OPTION)
        }
    }

    @Test
    fun `merges published prepacks that have items into the product options`() {
        val result = produce(
            prepacksData = PrepacksProducer.PrepacksData(
                publishedPrepacks = listOf(prepack(PREPACK_COLLECTION, listOf(IMMEDIATE_OPTION))),
                draftPrepacks = listOf(),
            ),
        )

        assertThat(result.product.options.map { it.token })
            .containsExactly(IMMEDIATE_OPTION, PREORDER_OPTION, PREPACK_COLLECTION)
    }

    @Test
    fun `drops published prepacks that have no items instead of failing the page`() {
        val result = produce(
            prepacksData = PrepacksProducer.PrepacksData(
                publishedPrepacks = listOf(
                    prepack(PREPACK_COLLECTION, listOf(IMMEDIATE_OPTION)),
                    prepack(ORPHANED_COLLECTION, listOf()),
                ),
                draftPrepacks = listOf(),
            ),
        )

        assertThat(result.product.options.map { it.token })
            .contains(PREPACK_COLLECTION)
            .doesNotContain(ORPHANED_COLLECTION)
    }

    /**
     * Layout's replicated [ProductCollection.products] is always empty, so the prepack summary has to take the
     * product token from the product itself rather than from the collection.
     */
    @Test
    fun `builds the prepack summary against the product token even though the collection carries no products`() {
        val result = produce(
            prepacksData = PrepacksProducer.PrepacksData(
                publishedPrepacks = listOf(prepack(PREPACK_COLLECTION, listOf(IMMEDIATE_OPTION))),
                draftPrepacks = listOf(),
            ),
        )

        val prepackOption = result.product.options.single { it.token == PREPACK_COLLECTION }
        assertThat(prepackOption.productToken).isEqualTo(PRODUCT_TOKEN)
    }

    @Test
    fun `throws not found when no options are left after prepack filtering`() {
        assertThatThrownBy { produce(layoutProduct = layoutProduct(options = listOf())) }
            .isInstanceOf(ApiException::class.java)
            .hasMessage("Product left with no options after transformations")
    }

    @Test
    fun `excludes draft-only prepack options when prepack option filtering is enabled`() {
        val result = produce(
            prepacksData = PrepacksProducer.PrepacksData(
                publishedPrepacks = listOf(),
                draftPrepacks = listOf(prepack("pc_draft", listOf(PREORDER_OPTION))),
            ),
            productPrepackSettings = openSizingDisabled,
        )

        assertThat(result.product.options.map { it.token }).containsExactly(IMMEDIATE_OPTION)
    }

    @Test
    fun `keeps draft-only prepack options when prepack option filtering is disabled`() {
        every { settings.get(ENABLE_PDP_OPTION_FILTERING_FOR_PREPACKS_260310) } returns false

        val result = produce(
            prepacksData = PrepacksProducer.PrepacksData(
                publishedPrepacks = listOf(),
                draftPrepacks = listOf(prepack("pc_draft", listOf(PREORDER_OPTION))),
            ),
            productPrepackSettings = openSizingDisabled,
        )

        assertThat(result.product.options.map { it.token }).containsExactly(IMMEDIATE_OPTION, PREORDER_OPTION)
    }

    @Test
    fun `keeps preorder options when the replicated counts show the product is not mixed`() {
        val result = produce(
            orderabilityCounts = ProductOrderabilityCounts(
                preorderableOptionsCount = 1L,
                immediatelyOrderableOptionsCount = 0L,
            ),
            shouldHidePreorderableProduct = true,
        )

        assertThat(result.product.options.map { it.token }).contains(PREORDER_OPTION)
    }

    @Test
    fun `hides preorder options when the replicated counts show the product is mixed`() {
        val result = produce(
            orderabilityCounts = ProductOrderabilityCounts(
                preorderableOptionsCount = 1L,
                immediatelyOrderableOptionsCount = 1L,
            ),
            shouldHidePreorderableProduct = true,
        )

        assertThat(result.product.options.map { it.token }).containsExactly(IMMEDIATE_OPTION)
    }

    @Test
    fun `keeps preorder options for a brand session even when the product is mixed`() {
        every { sessionData.isBrand } returns true

        val result = produce(
            orderabilityCounts = ProductOrderabilityCounts(
                preorderableOptionsCount = 1L,
                immediatelyOrderableOptionsCount = 1L,
            ),
            shouldHidePreorderableProduct = true,
        )

        assertThat(result.product.options.map { it.token }).contains(PREORDER_OPTION)
    }

    @Test
    fun `overrides the product name and description with the auto-capitalized values`() {
        val result = produce(
            productAutoCapitalization = autoCapitalization(
                name = "Linen Napkin",
                description = "A lovely linen napkin",
            ),
        )

        assertThat(result.capitalizedProductName.translated).isEqualTo("Linen Napkin")
        assertThat(result.capitalizedProductDescription?.translated).isEqualTo("A lovely linen napkin")
    }

    @Test
    fun `leaves the product name and description untouched when there is no auto capitalization`() {
        val result = produce()

        assertThat(result.capitalizedProductName.translated).isEqualTo("LINEN NAPKIN")
        assertThat(result.capitalizedProductDescription?.translated).isEqualTo("A LOVELY LINEN NAPKIN")
    }

    @Test
    fun `names the graph product in the viewer's locale so variationless suggested-order rows are translated`() {
        val result = produce(
            userTranslatedProductName = UserTranslatedString(
                translated = "SERVIETTE EN LIN",
                original = "LINEN NAPKIN",
                originalLocaleId = "en",
            ),
        )

        assertThat(result.product.name).isEqualTo("SERVIETTE EN LIN")
    }

    @Test
    fun `names the graph product with the translated name rather than its auto-capitalized form`() {
        val result = produce(
            productAutoCapitalization = autoCapitalization(name = "Serviette En Lin", description = null),
            userTranslatedProductName = UserTranslatedString(translated = "SERVIETTE EN LIN"),
        )

        assertThat(result.product.name).isEqualTo("SERVIETTE EN LIN")
    }

    @Test
    fun `clears the preorder shipping fields when the product is not preorderable`() {
        val result = produce(layoutProduct = layoutProduct(preorderable = false))

        with(result.product) {
            assertThat(expectedShipDate).isNull()
            assertThat(expectedShipWindowDays).isNull()
            assertThat(orderByDate).isNull()
        }
    }

    @Test
    fun `keeps the preorder shipping fields when the product is preorderable`() {
        val result = produce()

        with(result.product) {
            assertThat(expectedShipDate).isEqualTo(1_620_000_000_000L)
            assertThat(expectedShipWindowDays).isEqualTo(14L)
            assertThat(orderByDate).isEqualTo(1_630_000_000_000L)
        }
    }

    // The two tests below pin both sides of the PdpInfoHierarchyRedesignGate branch in `produces`. They use a
    // variation map whose selectable value is short ("S") and whose unselectable value is longer than the
    // 10-character short-name threshold, so the two code paths resolve to observably different display types:
    // computing over every value yields DROPDOWN, computing over only selectable values yields SINGLE.
    private fun singleSelectableOptionProduct(): LayoutProduct {
        return layoutProduct(
            options = listOf(layoutProductOption(IMMEDIATE_OPTION, "S", ProductOption.OrderabilityType.IMMEDIATE)),
            variationMap = sizeVariationMap("S", "EXTRA EXTRA LARGE"),
        )
    }

    private fun producedDisplayType(): VariationDisplayType? {
        val result = produce(layoutProduct = singleSelectableOptionProduct())

        return result.product.variationMap?.entries?.single()?.variationDisplayType
    }

    @Test
    fun `computes the variation display type over only selectable options`() {
        assertThat(producedDisplayType()).isEqualTo(VariationDisplayType.SINGLE)
    }

    private fun produce(
        layoutProduct: LayoutProduct = layoutProduct(),
        prepacksData: PrepacksProducer.PrepacksData = emptyPrepacksData,
        productPrepackSettings: ProductPrepackSettings = openSizingDisabled,
        productAutoCapitalization: AutoCapitalization.Values? = null,
        orderabilityCounts: ProductOrderabilityCounts? = ProductOrderabilityCounts(
            preorderableOptionsCount = 1L,
            immediatelyOrderableOptionsCount = 1L,
        ),
        shouldHidePreorderableProduct: Boolean = false,
        userTranslatedProductName: UserTranslatedString = UserTranslatedString(translated = "LINEN NAPKIN"),
    ): EnhancedProductProducer.EnhancedProductData {
        return producer.produces(
            sessionData = sessionData,
            baseProductData = BaseProductProducer.BaseProductData(
                product = layoutProduct,
                userTranslatedProductName = userTranslatedProductName,
                productMadeIn = null,
                productOrderabilityCounts = orderabilityCounts,
            ),
            onDemandTranslatedDescription = OnDemandTranslatedDescriptionProducer.OnDemandTranslatedDescription(
                UserTranslatedString(translated = "A LOVELY LINEN NAPKIN"),
            ),
            prepacksData = prepacksData,
            productPrepackSettings = productPrepackSettings,
            productAutoCapitalization = productAutoCapitalization,
            shouldHidePreorderableProduct = shouldHidePreorderableProduct,
        )
    }

    private fun layoutProduct(
        options: List<LayoutProductOption> = listOf(
            layoutProductOption(IMMEDIATE_OPTION, "S", ProductOption.OrderabilityType.IMMEDIATE),
            layoutProductOption(PREORDER_OPTION, "M", ProductOption.OrderabilityType.PREORDER),
        ),
        preorderable: Boolean = true,
        variationMap: ProductVariationMap = sizeVariationMap("S", "M"),
    ): LayoutProduct {
        return LayoutProduct(
            token = PRODUCT_TOKEN,
            brandToken = BRAND_TOKEN,
            name = "LINEN NAPKIN",
            description = "A LOVELY LINEN NAPKIN",
            state = Product.State.FOR_SALE,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            preorderable = preorderable,
            perStyleMinOrderQuantity = 0L,
            expectedShipDate = 1_620_000_000_000L,
            expectedShipWindowDays = 14L,
            orderByDate = 1_630_000_000_000L,
            variationMap = variationMap,
            optionTokens = options.mapNotNull { it.token },
            options = options,
        )
    }

    private fun sizeVariationMap(vararg sizes: String): ProductVariationMap {
        return ProductVariationMap(
            entries = listOf(
                ProductVariationMap.Entry(
                    name = "Size",
                    type = ProductVariationType.SIZE,
                    entryValues = sizes.map { ProductVariationMap.Entry.Value(value_ = it) },
                ),
            ),
        )
    }

    private fun layoutProductOption(
        token: String,
        size: String,
        orderabilityType: ProductOption.OrderabilityType,
    ): LayoutProductOption {
        return LayoutProductOption(
            token = token,
            brandToken = BRAND_TOKEN,
            productToken = PRODUCT_TOKEN,
            state = Product.State.FOR_SALE,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            type = ProductOption.Type.REGULAR,
            orderabilityType = orderabilityType,
            soldInPrePacks = false,
            variations = listOf(
                ProductVariation(name = "Size", value_ = size, type = ProductVariationType.SIZE),
            ),
        )
    }

    private fun autoCapitalization(name: String, description: String?): AutoCapitalization.Values {
        return mockk {
            every { this@mockk.name } returns name
            every { this@mockk.description } returns description
        }
    }

    private fun prepack(token: String, optionTokens: List<String>): ProductCollection {
        return ProductCollection(
            token = token,
            state = ProductCollection.State.PUBLISHED,
            name = "Prepack $token",
            description = "S(1) M(1)",
            type = ProductCollection.Type.PREPACK,
            items = optionTokens.map { optionToken ->
                ProductCollectionItem(
                    productToken = PRODUCT_TOKEN,
                    productOptionToken = optionToken,
                    quantity = 1L,
                )
            },
            createdAt = 0L,
            updatedAt = 0L,
        )
    }
}
