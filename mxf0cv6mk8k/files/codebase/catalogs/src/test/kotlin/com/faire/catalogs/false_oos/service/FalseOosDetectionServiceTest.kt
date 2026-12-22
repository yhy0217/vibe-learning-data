package com.faire.catalogs.false_oos.service

import com.faire.catalogs.false_oos.service.FalseOosDetectionService.FalseOosDetectionResult
import com.faire.catalogs.false_oos.service.FalseOosDetectionService.InventorySource
import com.faire.catalogs.false_oos.service.FalseOosDetectionService.OosProduct
import com.faire.catalogs.products.settings.CatalogsProductsSetting.EXCLUDE_DORMANT_FROM_OOS_NUDGES_260927
import com.faire.catalogs.settings.FalseOosNudgeSetting.FALSE_OOS_NUDGE_XP_260325
import com.faire.catalogs.web_bridge.service.search.WebBridgeInStockLookup
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.grpc.TestGrpcCall
import com.faire.core.cache.LoadingCacheClient
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.env.Env.Companion.PRODUCTION
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.pos.internal.GetBrandInventorySyncEnabledResponse
import com.faire.retailers.pos.internal.GetBrandLinkSummaryResponse
import com.faire.retailers.pos.internal.GetBrandProductOptionInventoryResponse
import com.faire.retailers.pos.internal.RetailersPosInternalClient
import com.faire.settings.Settings
import com.faire.shop_integration.BrandLinkSummary
import com.faire.shop_integration.RetailerPosLinkRef
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class FalseOosDetectionServiceTest {
    private val settings = mockk<Settings>(relaxed = true)
    private val fakeShopIntegrationClient = FakeRetailersPosInternalClient()
    private val fakeWebBridgeInStockLookup = FakeWebBridgeInStockLookup()
    private val fakeDataLoader = FakeDataLoader()
    private val redisOnlyCacheProvider = mockk<RedisOnlyCacheProvider>()
    private val cache = mockk<LoadingCacheClient<Token<BRAND>, FalseOosDetectionResult>>()
    private val cacheStore = mutableMapOf<Token<BRAND>, FalseOosDetectionResult>()
    private val cacheGetCalls = mutableListOf<Token<BRAND>>()
    private val cacheExpireAfters = mutableListOf<Duration>()

    private val brandToken = Token.generate<BRAND>()
    private val productTokenA = Token.generate<PRODUCT>()
    private val productOptionTokenA = Token.generate<PRODUCT_OPTION>()
    private val productTokenB = Token.generate<PRODUCT>()
    private val productOptionTokenB = Token.generate<PRODUCT_OPTION>()

    private lateinit var service: FalseOosDetectionService

    @BeforeEach
    fun setUp() {
        every {
            redisOnlyCacheProvider.getRedisLoadingCache<Token<BRAND>, FalseOosDetectionResult>(
                cacheName = any(),
                expireAfter = any(),
                valueTypeLiteral = any(),
                compression = any(),
                serializerFactory = any(),
                loader = any(),
                cacheSerializationPerformance = any(),
                productArea = any(),
            )
        } answers {
            cacheExpireAfters += arg<Duration>(1)
            val loader = arg<(Set<Token<BRAND>>) -> Map<Token<BRAND>, FalseOosDetectionResult>>(5)
            every { cache.get(any()) } answers {
                val key = firstArg<Token<BRAND>>()
                cacheGetCalls += key
                cacheStore.getOrPut(key) { loader.invoke(setOf(key)).getValue(key) }
            }
            cache
        }

        every {
            settings.getAndRecordAssignment(any<Token<BRAND>>(), FALSE_OOS_NUDGE_XP_260325)
        } returns true
        every {
            settings.getAndRecordAssignment(any<Token<BRAND>>(), EXCLUDE_DORMANT_FROM_OOS_NUDGES_260927)
        } returns false

        // Default downstream responses; individual tests override as needed.
        fakeShopIntegrationClient.stubGetBrandLinkSummary(summary = null)
        fakeShopIntegrationClient.stubGetBrandInventorySyncEnabled(enabled = false)
        fakeShopIntegrationClient.stubGetBrandProductOptionInventory(quantitiesByOptionId = mapOf())
        fakeWebBridgeInStockLookup.stubFindInStockFaireProductOptionTokens(setOf())

        service = buildService(env = FakeEnv(PRODUCTION))
    }

    private fun buildService(env: FakeEnv): FalseOosDetectionService {
        return FalseOosDetectionService(
            settings = settings,
            shopIntegrationClient = fakeShopIntegrationClient.mock,
            webBridgeInStockLookup = fakeWebBridgeInStockLookup.mock,
            dataLoader = fakeDataLoader.mock,
            redisOnlyCacheProvider = redisOnlyCacheProvider,
            env = env,
        )
    }

    @Test
    fun `control group returns shouldShowBanner=false without any downstream calls`() {
        every {
            settings.getAndRecordAssignment(brandToken, FALSE_OOS_NUDGE_XP_260325)
        } returns false

        val result = service.detectFalseOos(brandToken)

        assertThat(result.shouldShowBanner).isFalse()
        assertThat(result.falseOosCount).isEqualTo(0)
        assertThat(result.topProduct).isNull()
        assertThat(result.inventorySource).isNull()
        assertThat(result.isAutoSyncIneligible).isFalse()
        assertThat(result.falseOosProducts).isEmpty()

        assertThat(fakeDataLoader.findOosProductsForBrandCalls).isEmpty()
        assertThat(fakeShopIntegrationClient.getBrandLinkSummaryCallCount).isEqualTo(0)
        assertThat(fakeShopIntegrationClient.getBrandInventorySyncEnabledCallCount).isEqualTo(0)
        assertThat(fakeShopIntegrationClient.getBrandProductOptionInventoryCallCount).isEqualTo(0)
        assertThat(fakeWebBridgeInStockLookup.findInStockFaireProductOptionTokensCalls).isEmpty()
        assertThat(cacheGetCalls).isEmpty()
    }

    @Test
    fun `passes the brand's dormant exclusion gate to the OOS product load`() {
        every {
            settings.getAndRecordAssignment(brandToken, EXCLUDE_DORMANT_FROM_OOS_NUDGES_260927)
        } returns true

        service.detectFalseOos(brandToken)

        assertThat(fakeDataLoader.excludeDormantArgs).containsExactly(true)
    }

    @Test
    fun `loads dormant OOS products when the dormant exclusion gate is off`() {
        service.detectFalseOos(brandToken)

        assertThat(fakeDataLoader.excludeDormantArgs).containsExactly(false)
    }

    @Test
    fun `shopify brand with inventory sync enabled is ineligible`() {
        fakeDataLoader.stubFindOosProductsForBrand(
            brandToken,
            listOf(oosProduct(productTokenA, productOptionTokenA, last180DGmv = 100.0)),
        )
        fakeShopIntegrationClient.stubGetBrandLinkSummary(summary = shopifyLinkSummary())
        fakeShopIntegrationClient.stubGetBrandInventorySyncEnabled(enabled = true)

        val result = service.detectFalseOos(brandToken)

        assertThat(result.shouldShowBanner).isFalse()
        assertThat(result.falseOosCount).isEqualTo(0)
        assertThat(result.topProduct).isNull()
        assertThat(result.isAutoSyncIneligible).isTrue()
        assertThat(result.falseOosProducts).isEmpty()
        assertThat(fakeShopIntegrationClient.getBrandProductOptionInventoryCallCount).isEqualTo(0)
    }

    @Test
    fun `shopify happy path returns banner sorted by 180-day GMV`() {
        val candidateOption = Token.generate<PRODUCT_OPTION>()
        val candidateProduct = Token.generate<PRODUCT>()
        fakeDataLoader.stubFindOosProductsForBrand(
            brandToken,
            listOf(
                oosProduct(productTokenB, productOptionTokenB, last180DGmv = 50.0, productName = "B", productOptionName = "Bo"),
                oosProduct(productTokenA, productOptionTokenA, last180DGmv = 1_000.0, productName = "A", productOptionName = "Ao"),
                oosProduct(candidateProduct, candidateOption, last180DGmv = 999.0, productName = "C", productOptionName = "Co"),
            ),
        )
        fakeShopIntegrationClient.stubGetBrandLinkSummary(summary = shopifyLinkSummary())
        fakeShopIntegrationClient.stubGetBrandInventorySyncEnabled(enabled = false)
        fakeShopIntegrationClient.stubGetBrandProductOptionInventory(
            quantitiesByOptionId = mapOf(
                productOptionTokenA.id to 5L,
                productOptionTokenB.id to 1L,
                candidateOption.id to 0L,
            ),
        )

        val result = service.detectFalseOos(brandToken)

        assertThat(result.shouldShowBanner).isTrue()
        assertThat(result.falseOosCount).isEqualTo(2)
        assertThat(result.inventorySource).isEqualTo(InventorySource.SHOPIFY)
        assertThat(result.isAutoSyncIneligible).isFalse()
        assertThat(result.topProduct).isNotNull()
        assertThat(result.topProduct!!.productOptionToken).isEqualTo(productOptionTokenA)
        assertThat(result.topProduct!!.productName).isEqualTo("A")
        assertThat(result.falseOosProducts!!.map { it.productOptionToken })
            .containsExactly(productOptionTokenA, productOptionTokenB)
        assertThat(fakeWebBridgeInStockLookup.findInStockFaireProductOptionTokensCalls).isEmpty()
    }

    @Test
    fun `shopify path treats case-pack options as OOS when available units are below the case size`() {
        // Case size 6, only 4 units available: option is genuinely OOS (a full case cannot ship).
        // Case size 6, 12 units available: 2 full cases can ship - this is a false OOS.
        val belowCaseSizeOption = Token.generate<PRODUCT_OPTION>()
        val aboveCaseSizeOption = Token.generate<PRODUCT_OPTION>()
        fakeDataLoader.stubFindOosProductsForBrand(
            brandToken,
            listOf(
                oosProduct(productTokenA, belowCaseSizeOption, last180DGmv = 100.0, caseSize = 6L),
                oosProduct(productTokenB, aboveCaseSizeOption, last180DGmv = 50.0, caseSize = 6L),
            ),
        )
        fakeShopIntegrationClient.stubGetBrandLinkSummary(summary = shopifyLinkSummary())
        fakeShopIntegrationClient.stubGetBrandInventorySyncEnabled(enabled = false)
        fakeShopIntegrationClient.stubGetBrandProductOptionInventory(
            quantitiesByOptionId = mapOf(
                belowCaseSizeOption.id to 4L,
                aboveCaseSizeOption.id to 12L,
            ),
        )

        val result = service.detectFalseOos(brandToken)

        assertThat(result.shouldShowBanner).isTrue()
        assertThat(result.falseOosCount).isEqualTo(1)
        assertThat(result.topProduct!!.productOptionToken).isEqualTo(aboveCaseSizeOption)
    }

    @Test
    fun `second call within TTL is served from cache and skips full detection`() {
        fakeDataLoader.stubFindOosProductsForBrand(
            brandToken,
            listOf(oosProduct(productTokenA, productOptionTokenA, last180DGmv = 100.0)),
        )
        fakeShopIntegrationClient.stubGetBrandLinkSummary(summary = shopifyLinkSummary())
        fakeShopIntegrationClient.stubGetBrandInventorySyncEnabled(enabled = false)
        fakeShopIntegrationClient.stubGetBrandProductOptionInventory(
            quantitiesByOptionId = mapOf(productOptionTokenA.id to 7L),
        )

        val first = service.detectFalseOos(brandToken)
        val second = service.detectFalseOos(brandToken)

        assertThat(first).isEqualTo(second)
        assertThat(first.shouldShowBanner).isTrue()
        assertThat(fakeDataLoader.findOosProductsForBrandCalls).containsExactly(brandToken)
        assertThat(fakeShopIntegrationClient.getBrandLinkSummaryCallCount).isEqualTo(1)
        assertThat(fakeShopIntegrationClient.getBrandInventorySyncEnabledCallCount).isEqualTo(1)
        assertThat(fakeShopIntegrationClient.getBrandProductOptionInventoryCallCount).isEqualTo(1)
    }

    @Test
    fun `catalog-connect brand uses webbridge provider, no shopify RPC, sets CATALOG_CONNECT`() {
        fakeDataLoader.stubFindOosProductsForBrand(
            brandToken,
            listOf(
                oosProduct(productTokenA, productOptionTokenA, last180DGmv = 200.0),
                oosProduct(productTokenB, productOptionTokenB, last180DGmv = 1_500.0),
            ),
        )
        fakeShopIntegrationClient.stubGetBrandLinkSummary(summary = null)
        fakeWebBridgeInStockLookup.stubFindInStockFaireProductOptionTokens(
            setOf(productOptionTokenA.id, productOptionTokenB.id),
        )

        val result = service.detectFalseOos(brandToken)

        assertThat(result.shouldShowBanner).isTrue()
        assertThat(result.falseOosCount).isEqualTo(2)
        assertThat(result.inventorySource).isEqualTo(InventorySource.CATALOG_CONNECT)
        assertThat(result.topProduct!!.productOptionToken).isEqualTo(productOptionTokenB)
        assertThat(fakeWebBridgeInStockLookup.findInStockFaireProductOptionTokensCalls).containsExactly(
            FakeWebBridgeInStockLookup.FindInStockCall(
                brandToken = brandToken,
                faireProductOptionTokens = listOf(productOptionTokenA.id, productOptionTokenB.id),
            ),
        )
        assertThat(fakeShopIntegrationClient.getBrandProductOptionInventoryCallCount).isEqualTo(0)
        assertThat(fakeShopIntegrationClient.getBrandInventorySyncEnabledCallCount).isEqualTo(0)
    }

    @Test
    fun `catalog-connect ES lookup filters to in-stock options for CATALOG_CONNECT result`() {
        fakeDataLoader.stubFindOosProductsForBrand(
            brandToken,
            listOf(
                oosProduct(productTokenA, productOptionTokenA, last180DGmv = 250.0),
                oosProduct(productTokenB, productOptionTokenB, last180DGmv = 100.0),
            ),
        )
        fakeShopIntegrationClient.stubGetBrandLinkSummary(summary = null)
        // Only option A is reported in stock by the crawl; B stays genuinely OOS.
        fakeWebBridgeInStockLookup.stubFindInStockFaireProductOptionTokens(setOf(productOptionTokenA.id))

        val result = service.detectFalseOos(brandToken)

        assertThat(result.inventorySource).isEqualTo(InventorySource.CATALOG_CONNECT)
        assertThat(result.shouldShowBanner).isTrue()
        assertThat(result.falseOosProducts!!.map { it.productOptionToken }).containsExactly(productOptionTokenA)
        assertThat(fakeWebBridgeInStockLookup.findInStockFaireProductOptionTokensCalls.single().brandToken)
            .isEqualTo(brandToken)
    }

    @Test
    fun `cache TTL is 3 hours in production`() {
        // setUp builds the service with FakeEnv(PRODUCTION).
        assertThat(cacheExpireAfters).containsExactly(Duration.ofHours(3))
    }

    @Test
    fun `cache TTL is 1 minute on staging`() {
        cacheExpireAfters.clear()

        buildService(env = FakeEnv(STAGING2))

        assertThat(cacheExpireAfters).containsExactly(Duration.ofMinutes(1))
    }

    @Test
    fun `no OOS products returns shouldShowBanner=false without inventory source`() {
        fakeDataLoader.stubFindOosProductsForBrand(brandToken, listOf())

        val result = service.detectFalseOos(brandToken)

        assertThat(result.shouldShowBanner).isFalse()
        assertThat(result.falseOosCount).isEqualTo(0)
        assertThat(result.inventorySource).isNull()
        assertThat(fakeShopIntegrationClient.getBrandLinkSummaryCallCount).isEqualTo(0)
    }

    @Test
    fun `shopify path with no externally-in-stock options returns shouldShowBanner=false`() {
        fakeDataLoader.stubFindOosProductsForBrand(
            brandToken,
            listOf(oosProduct(productTokenA, productOptionTokenA, last180DGmv = 100.0)),
        )
        fakeShopIntegrationClient.stubGetBrandLinkSummary(summary = shopifyLinkSummary())
        fakeShopIntegrationClient.stubGetBrandInventorySyncEnabled(enabled = false)
        fakeShopIntegrationClient.stubGetBrandProductOptionInventory(
            quantitiesByOptionId = mapOf(productOptionTokenA.id to 0L),
        )

        val result = service.detectFalseOos(brandToken)

        assertThat(result.shouldShowBanner).isFalse()
        assertThat(result.falseOosCount).isEqualTo(0)
        assertThat(result.inventorySource).isEqualTo(InventorySource.SHOPIFY)
    }

    private fun oosProduct(
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        last180DGmv: Double,
        productName: String = "p-name",
        productOptionName: String = "po-name",
        caseSize: Long = 1L,
    ): OosProduct = OosProduct(
        productToken = productToken,
        productOptionToken = productOptionToken,
        productName = productName,
        productOptionName = productOptionName,
        last180DGmv = last180DGmv,
        caseSize = caseSize,
    )

    private fun shopifyLinkSummary(): BrandLinkSummary = BrandLinkSummary(
        link_ref = RetailerPosLinkRef(type = RetailerPosType.SHOPIFY),
    )

    /**
     * Fake wrapper around a relaxed mockk [RetailersPosInternalClient] that records each method
     * invocation so tests can assert on call counts without using verify().
     */
    private class FakeRetailersPosInternalClient {
        val mock: RetailersPosInternalClient = mockk(relaxed = true)
        var getBrandLinkSummaryCallCount: Int = 0
            private set
        var getBrandInventorySyncEnabledCallCount: Int = 0
            private set
        var getBrandProductOptionInventoryCallCount: Int = 0
            private set

        fun stubGetBrandLinkSummary(summary: BrandLinkSummary?) {
            every { mock.GetBrandLinkSummary() } answers {
                getBrandLinkSummaryCallCount += 1
                TestGrpcCall.makeGrpcCall { _ -> GetBrandLinkSummaryResponse(summary = summary) }
            }
        }

        fun stubGetBrandInventorySyncEnabled(enabled: Boolean) {
            every { mock.GetBrandInventorySyncEnabled() } answers {
                getBrandInventorySyncEnabledCallCount += 1
                TestGrpcCall.makeGrpcCall { _ -> GetBrandInventorySyncEnabledResponse(inventorySyncEnabled = enabled) }
            }
        }

        fun stubGetBrandProductOptionInventory(quantitiesByOptionId: Map<String, Long>) {
            every { mock.GetBrandProductOptionInventory() } answers {
                getBrandProductOptionInventoryCallCount += 1
                TestGrpcCall.makeGrpcCall { _ ->
                    GetBrandProductOptionInventoryResponse(productOptionTokenToAvailableQuantity = quantitiesByOptionId)
                }
            }
        }
    }

    /**
     * Fake wrapper around a relaxed mockk [WebBridgeInStockLookup] that records each
     * findInStockFaireProductOptionTokens call so tests can assert on call counts and arguments.
     */
    private class FakeWebBridgeInStockLookup {
        val mock: WebBridgeInStockLookup = mockk(relaxed = true)
        val findInStockFaireProductOptionTokensCalls: MutableList<FindInStockCall> = mutableListOf()

        fun stubFindInStockFaireProductOptionTokens(inStockTokens: Set<String>) {
            every { mock.findInStockFaireProductOptionTokens(any(), any()) } answers {
                findInStockFaireProductOptionTokensCalls += FindInStockCall(
                    brandToken = firstArg(),
                    faireProductOptionTokens = secondArg(),
                )
                inStockTokens
            }
        }

        data class FindInStockCall(
            val brandToken: Token<BRAND>,
            val faireProductOptionTokens: List<String>,
        )
    }

    /**
     * Fake wrapper around a relaxed mockk [FalseOosDetectionService.DataLoader] that records
     * each findOosProductsForBrand call.
     */
    private class FakeDataLoader {
        val mock: FalseOosDetectionService.DataLoader = mockk(relaxed = true)
        val findOosProductsForBrandCalls: MutableList<Token<BRAND>> = mutableListOf()
        val excludeDormantArgs: MutableList<Boolean> = mutableListOf()
        private val responsesByBrand: MutableMap<Token<BRAND>, List<OosProduct>> = mutableMapOf()

        init {
            every { mock.findOosProductsForBrand(any(), any()) } answers {
                val brandToken = firstArg<Token<BRAND>>()
                findOosProductsForBrandCalls += brandToken
                excludeDormantArgs += secondArg<Boolean>()
                responsesByBrand[brandToken] ?: listOf()
            }
        }

        fun stubFindOosProductsForBrand(brandToken: Token<BRAND>, products: List<OosProduct>) {
            responsesByBrand[brandToken] = products
        }
    }
}
