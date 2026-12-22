package com.faire.product_detail_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.pdp.PdpSetting.ENABLE_PDP_OPTION_FILTERING_FOR_PREPACKS_260310
import com.faire.prepack.PrePackSummary
import com.faire.prepack.PrePackUtils
import com.faire.prepack.PrePackUtils.DataLoader.PrePackUtilsProduct
import com.faire.product_detail_page.producers.PrepacksProducer
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOrderabilityCounts
import com.faire.proto.data.ProductPrepackSettings
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

private const val PRODUCT_TOKEN = "p_1"
private const val BRAND_TOKEN = "b_1"
private const val ACTIVE_OPTION = "po_active"
private const val DRAFT_OPTION = "po_draft"
private const val PREORDER_OPTION = "po_preorder"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageOptionsResolverTest {
    private val prePackUtils = mockk<PrePackUtils>(relaxed = true)
    private val settings = mockk<Settings> {
        every { get(ENABLE_PDP_OPTION_FILTERING_FOR_PREPACKS_260310) } returns false
    }
    private val resolver = ProductPageOptionsResolver(
        prePackUtils = prePackUtils,
        prepackSummaryFactory = mockk<PrePackSummary.Factory>(),
        settings = settings,
    )

    @ParameterizedTest
    @CsvSource(
        "true, po_active",
        "false, po_active|po_preorder",
    )
    fun `resolves the active options a retailer sees from the caller's inventory quantities`(
        hidesPreorders: Boolean,
        expectedOptionTokens: String,
    ) {
        val inventoryQuantities = mapOf<Token<PRODUCT_OPTION>, InventoryQuantity>(
            ACTIVE_OPTION.toToken<PRODUCT_OPTION>() to mockk(),
        )
        every {
            prePackUtils.enhanceProductsWithPrePacks(
                products = any(),
                prePackCollections = mapOf(PRODUCT_TOKEN.toToken<PRODUCT>() to listOf()),
                includeBackordered = any(),
                includeSalesPaused = any(),
                includeInactiveProducts = any(),
                inventoryQuantities = inventoryQuantities,
            )
        } answers { firstArg<Collection<PrePackUtilsProduct>>().toList() }

        val result = resolver.resolveVisibleOptions(
            product = LayoutProduct(
                token = PRODUCT_TOKEN,
                brandToken = BRAND_TOKEN,
                options = listOf(
                    layoutOption(ACTIVE_OPTION, Product.LifecycleState.PUBLISHED, ProductOption.OrderabilityType.IMMEDIATE),
                    layoutOption(DRAFT_OPTION, Product.LifecycleState.DRAFT, ProductOption.OrderabilityType.IMMEDIATE),
                    layoutOption(PREORDER_OPTION, Product.LifecycleState.PUBLISHED, ProductOption.OrderabilityType.PREORDER),
                ),
            ),
            productOrderabilityCounts = ProductOrderabilityCounts(
                preorderableOptionsCount = 1L,
                immediatelyOrderableOptionsCount = 1L,
            ),
            prepacksData = PrepacksProducer.PrepacksData(publishedPrepacks = listOf(), draftPrepacks = listOf()),
            productPrepackSettings = ProductPrepackSettings(enableOpenSizingForUnpublishedPrePacks = false),
            inventoryQuantities = inventoryQuantities,
            shouldHidePreorderableProduct = hidesPreorders,
        )

        assertThat(result.map { it.token }).containsExactlyElementsOf(expectedOptionTokens.split("|"))
    }

    @ParameterizedTest
    @CsvSource(
        "true, true, po_active|po_draft|po_preorder",
        "false, true, po_active",
        "false, false, po_active|po_preorder",
    )
    fun `filters inactive and hidden preorder options only for retailers`(
        isBrandOrEmployee: Boolean,
        hidesPreorders: Boolean,
        expectedOptionTokens: String,
    ) {
        val result = resolver.filterVisibleOptions(
            productAfterPrepackFiltering = Product(
                token = PRODUCT_TOKEN,
                preorderable = true,
                productOrderabilityCounts = ProductOrderabilityCounts(
                    preorderableOptionsCount = 1L,
                    immediatelyOrderableOptionsCount = 1L,
                ),
                options = listOf(
                    option(ACTIVE_OPTION, Product.LifecycleState.PUBLISHED, ProductOption.OrderabilityType.IMMEDIATE),
                    option(DRAFT_OPTION, Product.LifecycleState.DRAFT, ProductOption.OrderabilityType.IMMEDIATE),
                    option(PREORDER_OPTION, Product.LifecycleState.PUBLISHED, ProductOption.OrderabilityType.PREORDER),
                ),
            ),
            isBrandOrEmployee = isBrandOrEmployee,
            shouldHidePreorderableProduct = hidesPreorders,
        )

        assertThat(result.options.map { it.token }).containsExactlyElementsOf(expectedOptionTokens.split("|"))
    }

    private fun layoutOption(
        token: String,
        lifecycleState: Product.LifecycleState,
        orderabilityType: ProductOption.OrderabilityType,
    ): LayoutProductOption {
        return LayoutProductOption(
            token = token,
            brandToken = BRAND_TOKEN,
            productToken = PRODUCT_TOKEN,
            state = Product.State.FOR_SALE,
            lifecycleState = lifecycleState,
            orderabilityType = orderabilityType,
        )
    }

    private fun option(
        token: String,
        lifecycleState: Product.LifecycleState,
        orderabilityType: ProductOption.OrderabilityType,
    ): ProductOption {
        return ProductOption(
            token = token,
            productToken = PRODUCT_TOKEN,
            state = Product.State.FOR_SALE,
            lifecycleState = lifecycleState,
            orderabilityType = orderabilityType,
        )
    }
}
