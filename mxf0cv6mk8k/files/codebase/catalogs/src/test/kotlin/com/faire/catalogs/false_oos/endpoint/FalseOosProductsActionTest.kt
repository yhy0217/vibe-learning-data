package com.faire.catalogs.false_oos.endpoint

import com.faire.api.isForbidden
import com.faire.catalogs.false_oos.service.FalseOosDetectionService
import com.faire.catalogs.false_oos.service.FalseOosDetectionService.FalseOosDetectionResult
import com.faire.catalogs.false_oos.service.FalseOosDetectionService.InventorySource
import com.faire.catalogs.false_oos.service.FalseOosDetectionService.OosProduct
import com.faire.catalogs.false_oos.service.FalseOosInventoryDataLoader
import com.faire.catalogs.false_oos.service.FalseOosInventoryQuantities
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.EncodedCursor
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.google.gson.Gson
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.data.InventoryQuantity as ProtoInventoryQuantity

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class FalseOosProductsActionTest {
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val sessionData = mockk<SessionData>()
    private val fakeFalseOosDetectionService = FakeFalseOosDetectionService()
    private val fakeFalseOosInventoryDataLoader = FakeFalseOosInventoryDataLoader()
    private val gson = Gson()

    private val brandToken = Token.generate<BRAND>()

    private lateinit var action: FalseOosProductsAction

    @BeforeEach
    fun setUp() {
        every { sessionDataProvider.getOrThrow() } returns sessionData
        every { sessionData.isUserOf(any()) } returns true
        fakeFalseOosInventoryDataLoader.stubDefault { tokens ->
            tokens.associateWith { defaultInventory(onHand = 0, committed = 0) }
        }

        action = FalseOosProductsAction(
            sessionDataProvider = sessionDataProvider,
            falseOosDetectionService = fakeFalseOosDetectionService.mock,
            inventoryDataLoader = fakeFalseOosInventoryDataLoader.mock,
            gson = gson,
        )
    }

    @Test
    fun `returns first page from cached detection result without re-running detection`() {
        val products = (1..3).map { oosProduct(gmv = (100 - it).toDouble(), name = "p$it") }
        fakeFalseOosDetectionService.stubDetectFalseOos(brandToken, detectionResult(falseOosProducts = products))

        val response = action.getFalseOosProducts(
            brandTokenString = brandToken.id,
            cursor = null,
            requestLimit = null,
        )

        assertThat(response.brandToken).isEqualTo(brandToken.id)
        assertThat(response.products.map { it.productName }).containsExactly("p1", "p2", "p3")
        assertThat(response.totalResults).isEqualTo(3)
        assertThat(response.nextCursor).isNull()
        assertThat(fakeFalseOosDetectionService.detectFalseOosCalls).containsExactly(brandToken)
    }

    @Test
    fun `cache miss path returns first page (loading cache triggers full detection)`() {
        // From the controller's perspective, "cache miss" is opaque; it just calls detectFalseOos which
        // internally hits the loading cache. We assert the controller surfaces the loaded result.
        val products = listOf(oosProduct(gmv = 200.0, name = "topGmv"))
        fakeFalseOosDetectionService.stubDetectFalseOos(brandToken, detectionResult(falseOosProducts = products))

        val response = action.getFalseOosProducts(
            brandTokenString = brandToken.id,
            cursor = null,
            requestLimit = null,
        )

        assertThat(response.products).hasSize(1)
        assertThat(response.products.single().productName).isEqualTo("topGmv")
        assertThat(fakeFalseOosDetectionService.detectFalseOosCalls).containsExactly(brandToken)
    }

    @Test
    fun `cursor pagination returns correct page without re-fetching earlier pages`() {
        val products = (1..7).map { oosProduct(gmv = (200 - it).toDouble(), name = "p$it") }
        fakeFalseOosDetectionService.stubDetectFalseOos(brandToken, detectionResult(falseOosProducts = products))

        val firstPage = action.getFalseOosProducts(
            brandTokenString = brandToken.id,
            cursor = null,
            requestLimit = 3,
        )
        assertThat(firstPage.products.map { it.productName }).containsExactly("p1", "p2", "p3")
        assertThat(firstPage.nextCursor).isNotNull()
        assertThat(firstPage.totalResults).isEqualTo(7)

        val secondPage = action.getFalseOosProducts(
            brandTokenString = brandToken.id,
            cursor = firstPage.nextCursor,
            requestLimit = 3,
        )
        assertThat(secondPage.products.map { it.productName }).containsExactly("p4", "p5", "p6")
        assertThat(secondPage.nextCursor).isNotNull()

        val thirdPage = action.getFalseOosProducts(
            brandTokenString = brandToken.id,
            cursor = secondPage.nextCursor,
            requestLimit = 3,
        )
        assertThat(thirdPage.products.map { it.productName }).containsExactly("p7")
        assertThat(thirdPage.nextCursor).isNull()
    }

    @Test
    fun `auto-sync brand returns HTTP 403`() {
        fakeFalseOosDetectionService.stubDetectFalseOos(
            brandToken,
            detectionResult(falseOosProducts = listOf(), isAutoSyncIneligible = true),
        )

        assertThatThrownBy {
            action.getFalseOosProducts(
                brandTokenString = brandToken.id,
                cursor = null,
                requestLimit = null,
            )
        }.isForbidden()
    }

    @Test
    fun `inventory, image, and order-quantity fields come from EAGER-joined data loader`() {
        val product = oosProduct(gmv = 1.0)
        fakeFalseOosDetectionService.stubDetectFalseOos(brandToken, detectionResult(falseOosProducts = listOf(product)))
        fakeFalseOosInventoryDataLoader.stubLoadInventoryByProductOptionToken(
            tokens = listOf(product.productOptionToken),
            result = mapOf(
                product.productOptionToken to FalseOosInventoryQuantities(
                    onHandInventory = quantity(7),
                    committedInventory = quantity(3),
                    imageUrl = "https://cdn.faire.com/thumb.jpg",
                    minOrderQuantity = 2,
                    unitMultiplier = 1,
                ),
            ),
        )

        val response = action.getFalseOosProducts(
            brandTokenString = brandToken.id,
            cursor = null,
            requestLimit = null,
        )

        val proto = response.products.single()
        assertThat(proto.onHandInventory?.quantity).isEqualTo(7L)
        assertThat(proto.committedInventory?.quantity).isEqualTo(3L)
        assertThat(proto.imageUrl).isEqualTo("https://cdn.faire.com/thumb.jpg")
        assertThat(proto.minOrderQuantity).isEqualTo(2L)
        assertThat(proto.unitMultiplier).isEqualTo(1L)
        // The data loader is invoked exactly once per page, with only the in-page tokens — no extra
        // queries beyond the single product-option lookup that EAGER-loads inventory.
        assertThat(fakeFalseOosInventoryDataLoader.loadInventoryByProductOptionTokenCalls)
            .containsExactly(listOf(product.productOptionToken))
    }

    @Test
    fun `forbidden when session does not own brand`() {
        every { sessionData.isUserOf(any()) } returns false

        assertThatThrownBy {
            action.getFalseOosProducts(
                brandTokenString = brandToken.id,
                cursor = null,
                requestLimit = null,
            )
        }.isForbidden()
    }

    @Test
    fun `default page size is 50`() {
        val products = (1..75).map { oosProduct(gmv = (200 - it).toDouble(), name = "p$it") }
        fakeFalseOosDetectionService.stubDetectFalseOos(brandToken, detectionResult(falseOosProducts = products))

        val response = action.getFalseOosProducts(
            brandTokenString = brandToken.id,
            cursor = null,
            requestLimit = null,
        )

        assertThat(response.products).hasSize(50)
        assertThat(response.nextCursor).isNotNull()
    }

    @Test
    fun `invalid cursor falls back to first page`() {
        val products = listOf(oosProduct(gmv = 1.0, name = "only"))
        fakeFalseOosDetectionService.stubDetectFalseOos(brandToken, detectionResult(falseOosProducts = products))

        val response = action.getFalseOosProducts(
            brandTokenString = brandToken.id,
            cursor = "not-a-real-cursor",
            requestLimit = null,
        )

        assertThat(response.products.map { it.productName }).containsExactly("only")
    }

    @Test
    fun `cursor past the end returns an empty page with no nextCursor`() {
        val products = (1..2).map { oosProduct(gmv = (10 - it).toDouble(), name = "p$it") }
        fakeFalseOosDetectionService.stubDetectFalseOos(brandToken, detectionResult(falseOosProducts = products))

        val firstPage = action.getFalseOosProducts(
            brandTokenString = brandToken.id,
            cursor = null,
            requestLimit = 2,
        )
        assertThat(firstPage.nextCursor).isNull()

        // Force the cursor to exceed the list size.
        val response = action.getFalseOosProducts(
            brandTokenString = brandToken.id,
            cursor = EncodedCursor.encode(gson, mapOf("offset" to 99)).value,
            requestLimit = 2,
        )

        assertThat(response.products).isEmpty()
        assertThat(response.nextCursor).isNull()
        assertThat(response.totalResults).isEqualTo(2)
    }

    private fun oosProduct(
        gmv: Double,
        name: String = "p-name",
        productOptionName: String = "po-name",
    ): OosProduct = OosProduct(
        productToken = Token.generate<PRODUCT>(),
        productOptionToken = Token.generate<PRODUCT_OPTION>(),
        productName = name,
        productOptionName = productOptionName,
        last180DGmv = gmv,
        caseSize = 1L,
    )

    private fun detectionResult(
        falseOosProducts: List<OosProduct>,
        isAutoSyncIneligible: Boolean = false,
    ): FalseOosDetectionResult = FalseOosDetectionResult(
        shouldShowBanner = falseOosProducts.isNotEmpty(),
        falseOosCount = falseOosProducts.size,
        topProduct = null,
        falseOosProducts = falseOosProducts,
        inventorySource = InventorySource.SHOPIFY,
        isAutoSyncIneligible = isAutoSyncIneligible,
    )

    private fun defaultInventory(onHand: Long, committed: Long): FalseOosInventoryQuantities = FalseOosInventoryQuantities(
        onHandInventory = quantity(onHand),
        committedInventory = quantity(committed),
    )

    private fun quantity(value: Long): ProtoInventoryQuantity = ProtoInventoryQuantity(
        type = ProtoInventoryQuantity.Type.QUANTITY,
        quantity = value,
    )

    /**
     * Fake wrapper around a relaxed mockk [FalseOosDetectionService] that records each
     * detectFalseOos invocation so tests can assert on call counts and arguments.
     */
    private class FakeFalseOosDetectionService {
        val mock: FalseOosDetectionService = mockk(relaxed = true)
        val detectFalseOosCalls: MutableList<Token<BRAND>> = mutableListOf()
        private val responsesByBrand: MutableMap<Token<BRAND>, FalseOosDetectionResult> = mutableMapOf()

        init {
            every { mock.detectFalseOos(any()) } answers {
                val brandToken = firstArg<Token<BRAND>>()
                detectFalseOosCalls += brandToken
                responsesByBrand.getValue(brandToken)
            }
        }

        fun stubDetectFalseOos(brandToken: Token<BRAND>, result: FalseOosDetectionResult) {
            responsesByBrand[brandToken] = result
        }
    }

    /**
     * Fake wrapper around a relaxed mockk [FalseOosInventoryDataLoader] that records each
     * loadInventoryByProductOptionToken call so tests can assert on call counts and arguments
     * without using verify().
     */
    private class FakeFalseOosInventoryDataLoader {
        val mock: FalseOosInventoryDataLoader = mockk(relaxed = true)
        val loadInventoryByProductOptionTokenCalls: MutableList<List<Token<PRODUCT_OPTION>>> = mutableListOf()
        private val responsesByTokens:
            MutableMap<List<Token<PRODUCT_OPTION>>, Map<Token<PRODUCT_OPTION>, FalseOosInventoryQuantities>> = mutableMapOf()
        private var defaultResponder:
            (List<Token<PRODUCT_OPTION>>) -> Map<Token<PRODUCT_OPTION>, FalseOosInventoryQuantities> = { mapOf() }

        init {
            every { mock.loadInventoryByProductOptionToken(any()) } answers {
                val tokens = firstArg<List<Token<PRODUCT_OPTION>>>()
                loadInventoryByProductOptionTokenCalls += tokens
                responsesByTokens[tokens] ?: defaultResponder(tokens)
            }
        }

        fun stubDefault(responder: (List<Token<PRODUCT_OPTION>>) -> Map<Token<PRODUCT_OPTION>, FalseOosInventoryQuantities>) {
            defaultResponder = responder
        }

        fun stubLoadInventoryByProductOptionToken(
            tokens: List<Token<PRODUCT_OPTION>>,
            result: Map<Token<PRODUCT_OPTION>, FalseOosInventoryQuantities>,
        ) {
            responsesByTokens[tokens] = result
        }
    }
}
