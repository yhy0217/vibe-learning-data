package com.faire.layout.pages.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.runIfNotNull
import com.faire.common.toToken
import com.faire.core.cache.FakeWireCache
import com.faire.core.cache.WireCache
import com.faire.core.cache.action_scope.ActionScopeCacheableModule
import com.faire.core.inject.ActionScoper
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.layout.CoreLayoutModule
import com.faire.layout.LayoutComponentTestModule
import com.faire.layout.LayoutServiceSetting.PDP_MINI_SHOP_BRAND_BESTSELLERS_GATE_ENABLED
import com.faire.layout.TestActionScopedLayoutRetailerModule
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_page.BestsellerProducts
import com.faire.layout.product_page.MiniShopBrandBestsellersCarouselGate
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TestLayoutElementEnricherModule
import com.faire.orders.RetailerOrderedBrandsCache
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_BTF_260810
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.SearchBrandProductsRpcRequest.Caller
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.SearchBrandProductsClient
import com.faire.search.SearchBrandProductsClient.SearchBrandProductResponse
import com.faire.search.client.utils.ResponsePaginationData
import com.faire.settings.SettingsMutator
import com.squareup.wire.Message
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.awaitility.Awaitility
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.atomic.AtomicInteger

private const val POST_SLOTTING_CANDIDATE_SET_ID = "post_slotting_candidate_set_id"
private const val WAIT_SECONDS = 5L
private val BESTSELLERS_CONTAINER_DEFINITION = ProductContainerDefinition(
    productSurfaceContainer = ProductSurfaceContainer.PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL,
    productContainerVariant = ProductContainerVariant.PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL_BESTSELLERS,
)

@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = false)
internal class MiniShopBrandBestsellersCarouselGateTest {
    @Inject private lateinit var searchBrandProductsClient: SearchBrandProductsClient
    @Inject private lateinit var retailerOrderedBrandsCache: RetailerOrderedBrandsCache
    @Inject private lateinit var actionScoper: ActionScoper

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(LayoutComponentTestModule(installSettingsModules = true))
            install(TestLayoutElementEnricherModule)
            install(TestStringTranslatorModule)
            bind<SearchBrandProductsClient>().toInstance(mockk<SearchBrandProductsClient>())
            bind<RetailerOrderedBrandsCache>().toInstance(mockk<RetailerOrderedBrandsCache>())
            bind<ShouldShowVerticalImageChecker>().toInstance(mockk(relaxed = true))
            bind<WireCache>().toInstance(FakeWireCache())
            install(ActionScopeCacheableModule)
            install(CoreLayoutModule)
            install(TestActionScopedLayoutRetailerModule)
        }
    }

    @Inject
    private lateinit var gate: MiniShopBrandBestsellersCarouselGate

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(PDP_MINI_SHOP_BRAND_BESTSELLERS_GATE_ENABLED, true)
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_BTF_260810, false)
        every { retailerOrderedBrandsCache.isFirstOrderForBrand(any(), any(), any()) } returns true
        stubSearch { bestsellersResponse(6) }
    }

    @Test
    fun `bestsellers carousel takes the slot when the brand has enough bestsellers`() {
        with(evaluate()!!) {
            assertThat(productTokens.map { it.id }).containsExactlyElementsOf(List(6) { "p_bs_$it" })
            assertThat(postSlottingCandidateSetId).isEqualTo(POST_SLOTTING_CANDIDATE_SET_ID)
        }
    }

    @ParameterizedTest
    @CsvSource("false,4,false", "false,5,true", "true,5,false", "true,6,true")
    fun `control needs a full row of distinct non-anchor products`(redesign: Boolean, count: Int, takesSlot: Boolean) {
        settingsMutator.writeSingleValue(PDP_INFO_HIERARCHY_REDESIGN_BTF_260810, redesign)
        val response = bestsellersResponse(count, includeToken = "p_123".toToken())
        stubSearch { response.copy(productTokens = response.productTokens + response.productTokens) }

        assertThat(evaluate() != null).isEqualTo(takesSlot)
    }

    @Test
    fun `is ineligible on a legacy non-SDUI request that the bestsellers carousel cannot serve`() {
        val result = actionScopedRequestInformationProvider.enteringActionScope {
            gate.produces(buildLayoutCompilerContext(request = ProductPageLayoutRequest(isSDUI = false))).takesSlot()
        }

        assertThat(result).isFalse()
    }

    @Test
    fun `collection carousel keeps the slot when the retailer has already ordered from the brand`() {
        every { retailerOrderedBrandsCache.isFirstOrderForBrand(any(), any(), any()) } returns false

        assertThat(evaluate()).isNull()
    }

    @Test
    fun `fetches the bestsellers only once across repeated evaluations within a request`() {
        val fetchCount = stubCountingBestsellers(6)

        actionScopedRequestInformationProvider.enteringActionScope {
            val raw = gate.fetchBestsellerProducts(buildLayoutCompilerContext())
            assertThat(gate.produces(buildLayoutCompilerContext()).eligibleProducts()).isSameAs(raw)
        }

        assertThat(fetchCount.get()).isEqualTo(1)
    }

    @Test
    fun `each request has a fresh decision and raw results stay isolated by lookup identity`() {
        val fetchCount = stubCountingBestsellers(6)
        actionScopedRequestInformationProvider.enteringActionScope {
            gate.fetchBestsellerProducts(buildLayoutCompilerContext())
            gate.fetchBestsellerProducts(buildLayoutCompilerContext(brandToken = Token.generate()))
            gate.fetchBestsellerProducts(buildLayoutCompilerContext(retailerToken = Token.generate()))
            gate.fetchBestsellerProducts(buildLayoutCompilerContext(productToken = Token.generate()))
            gate.fetchBestsellerProducts(buildLayoutCompilerContext(requestId = "another-request"))
        }
        assertThat(fetchCount.get()).isEqualTo(5)
        assertThat(evaluate()).isNotNull()
        assertThat(fetchCount.get()).isEqualTo(6)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `overlapping control readers share one lazy result and the next action reads again`(searchFails: Boolean) {
        val historyReads = AtomicInteger()
        every { retailerOrderedBrandsCache.isFirstOrderForBrand(any(), any(), any()) } answers {
            historyReads.incrementAndGet()
            true
        }
        val searches = AtomicInteger()
        val searchStarted = CountDownLatch(1)
        val releaseSearch = CountDownLatch(1)
        val collectionReader = CompletableFuture<Thread>()
        stubSearch {
            val firstSearch = searches.incrementAndGet() == 1
            searchStarted.countDown()
            assertThat(releaseSearch.await(WAIT_SECONDS * 2, SECONDS)).isTrue()
            if (firstSearch && searchFails) error("unavailable")
            bestsellersResponse(6)
        }

        val executor = Executors.newFixedThreadPool(2)
        try {
            actionScopedRequestInformationProvider.enteringActionScope {
                val decision = gate.produces(buildLayoutCompilerContext())
                assertThat(historyReads.get()).isEqualTo(0)
                assertThat(searches.get()).isEqualTo(0)
                val products = executor.submit(actionScoper.propagate(Callable { decision.eligibleProducts() }))
                assertThat(searchStarted.await(WAIT_SECONDS, SECONDS)).isTrue()
                val readSlot = Callable {
                    collectionReader.complete(Thread.currentThread())
                    decision.takesSlot()
                }
                val takesSlot = executor.submit(actionScoper.propagate(readSlot))
                val reader = collectionReader.get(WAIT_SECONDS, SECONDS)
                Awaitility.await().atMost(WAIT_SECONDS, SECONDS).until {
                    reader.state == Thread.State.BLOCKED || historyReads.get() > 1 || takesSlot.isDone
                }
                assertThat(historyReads.get()).isEqualTo(1)
                assertThat(takesSlot.isDone).isFalse()
                releaseSearch.countDown()
                assertThat(takesSlot.get(WAIT_SECONDS, SECONDS)).isEqualTo(!searchFails)
                val result = products.get(WAIT_SECONDS, SECONDS)
                assertThat(result).isSameAs(decision.eligibleProducts())
                if (searchFails) {
                    assertThat(result).isNull()
                } else {
                    assertThat(result!!.postSlottingCandidateSetId).isEqualTo(POST_SLOTTING_CANDIDATE_SET_ID)
                }
            }
        } finally {
            releaseSearch.countDown()
            executor.shutdownNow()
        }
        assertThat(searches.get()).isEqualTo(1)
        assertThat(evaluate()).isNotNull()
        assertThat(historyReads.get()).isEqualTo(2)
        assertThat(searches.get()).isEqualTo(2)
    }

    @Test
    fun `both readers receive an unexpected history error without a second attempt`() {
        val failure = IllegalStateException("history unavailable")
        val reads = AtomicInteger()
        every { retailerOrderedBrandsCache.isFirstOrderForBrand(any(), any(), any()) } answers {
            reads.incrementAndGet()
            throw failure
        }

        actionScopedRequestInformationProvider.enteringActionScope {
            val decision = gate.produces(buildLayoutCompilerContext())
            assertThatThrownBy { decision.takesSlot() }.isSameAs(failure)
            assertThatThrownBy { decision.eligibleProducts() }.isSameAs(failure)
        }

        assertThat(reads.get()).isEqualTo(1)
    }

    @Test
    fun `is ineligible without fetching bestsellers when the gate is disabled`() {
        settingsMutator.writeSingleValue(PDP_MINI_SHOP_BRAND_BESTSELLERS_GATE_ENABLED, false)
        val fetchCount = stubCountingBestsellers(6)
        every { retailerOrderedBrandsCache.isFirstOrderForBrand(any(), any(), any()) } throws AssertionError("unexpected history lookup")

        assertThat(evaluate()).isNull()
        assertThat(fetchCount.get()).isEqualTo(0)
    }

    @Test
    fun `raw retrieval bypasses the legacy switch and retains short unique products without the anchor`() {
        settingsMutator.writeSingleValue(PDP_MINI_SHOP_BRAND_BESTSELLERS_GATE_ENABLED, false)
        val response = bestsellersResponse(2, includeToken = "p_123".toToken())
        stubSearch { response.copy(productTokens = response.productTokens + response.productTokens) }

        val result = actionScopedRequestInformationProvider.enteringActionScope {
            gate.fetchBestsellerProducts(buildLayoutCompilerContext())
        }
        assertThat(result!!.productTokens.map { it.id }).containsExactly("p_bs_0", "p_bs_1")
        assertThat(result.postSlottingCandidateSetId).isEqualTo(POST_SLOTTING_CANDIDATE_SET_ID)
    }

    @Test
    fun `raw retrieval skips search when product or request is missing`() {
        val count = stubCountingBestsellers(6)
        actionScopedRequestInformationProvider.enteringActionScope {
            assertThat(gate.fetchBestsellerProducts(buildLayoutCompilerContext(productToken = null))).isNull()
            assertThat(gate.fetchBestsellerProducts(buildLayoutCompilerContext(requestId = null))).isNull()
            assertThat(gate.fetchBestsellerProducts(buildLayoutCompilerContext(brandToken = null))).isNull()
            assertThat(gate.fetchBestsellerProducts(buildLayoutCompilerContext(retailerToken = null))).isNull()
        }
        assertThat(count.get()).isEqualTo(0)
    }

    @Test
    fun `failed raw search is cached for legacy arbitration`() {
        val count = AtomicInteger()
        stubSearch {
            count.incrementAndGet()
            error("unavailable")
        }
        actionScopedRequestInformationProvider.enteringActionScope {
            assertThat(gate.fetchBestsellerProducts(buildLayoutCompilerContext())!!.productTokens).isEmpty()
            assertThat(gate.produces(buildLayoutCompilerContext()).takesSlot()).isFalse()
        }
        assertThat(count.get()).isEqualTo(1)
    }

    private fun evaluate(): BestsellerProducts? {
        return actionScopedRequestInformationProvider.enteringActionScope {
            gate.produces(buildLayoutCompilerContext()).eligibleProducts()
        }
    }

    private fun stubCountingBestsellers(count: Int): AtomicInteger {
        val fetchCount = AtomicInteger(0)
        stubSearch {
            fetchCount.incrementAndGet()
            bestsellersResponse(count)
        }
        return fetchCount
    }

    private fun stubSearch(response: () -> SearchBrandProductResponse) {
        every {
            searchBrandProductsClient.searchBrandProducts(
                caller = Caller.MINI_SHOP_BRAND_BESTSELLERS,
                brandToken = any(),
                retailerToken = any(),
                paginationData = any(),
                category = any(),
                requestId = any(),
                productContainerDefinition = BESTSELLERS_CONTAINER_DEFINITION,
            )
        } answers { response() }
    }

    private fun bestsellersResponse(
        count: Int,
        includeToken: Token<PRODUCT>? = null,
    ): SearchBrandProductResponse {
        val productTokens = (includeToken?.let { listOf(it) } ?: listOf()) +
            List(count) { "p_bs_$it".toToken<PRODUCT>() }
        return SearchBrandProductResponse(
            productTokens = productTokens,
            paginationData = ResponsePaginationData(
                pageNumber = 1L,
                pageSize = productTokens.size.toLong(),
                pageCount = 1L,
                totalResults = productTokens.size.toLong(),
            ),
            requestId = "req123",
            postSlottingCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID,
        )
    }

    private fun buildLayoutCompilerContext(
        request: Message<*, *> = ProductPageLayoutRequest(isSDUI = true),
        retailerToken: Token<RETAILER>? = "r_123".toToken(),
        productToken: Token<PRODUCT>? = "p_123".toToken(),
        brandToken: Token<BRAND>? = "b_123".toToken(),
        requestId: String? = "req123",
    ): LayoutCompilerContext {
        val sessionData = if (retailerToken != null) {
            sessionDataProvider.setRetailerUser()
        } else {
            sessionDataProvider.setLoggedOutUser()
        }
        val retailer = retailerToken?.let { LayoutRetailer(token = it.id, lastOrderedAtMillis = 123L) }
        return TestLayoutCompilerContext(retailerToken, sessionData, retailer)
            .runIfNotNull(brandToken) {
                setBrand(LayoutBrand(token = it.id, name = "Test Brand")) as TestLayoutCompilerContext
            }
            .setRequest(request)
            .runIfNotNull(productToken) { setIdentifier(it.id) }
            .runIfNotNull(requestId) { setRequestId(it) }
    }

    private class TestLayoutCompilerContext(
        override val retailerTokenOptional: Token<RETAILER>?,
        override val sessionData: SessionData,
        override val retailer: LayoutRetailer?,
    ) : UnimplementedLayoutCompilerContext() {
        override val requestInformation: RequestInformation = mockk {
            every { isIosApp } returns false
            every { isAndroidApp } returns false
        }
    }
}
