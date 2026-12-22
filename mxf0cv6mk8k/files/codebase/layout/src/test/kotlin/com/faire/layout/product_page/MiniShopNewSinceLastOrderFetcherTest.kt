package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toDateTime
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_page.MoreFromBrandRecommendationService.Companion.MINI_SHOP_CAROUSEL_MAX_PRODUCTS
import com.faire.layout.product_page.MoreFromBrandRecommendationService.Companion.PDP_PRODUCT_EXCLUSION_CAPACITY
import com.faire.layout.product_page.metrics.MiniShopNewSinceFailedMetric
import com.faire.layout.product_page.metrics.MiniShopNewSinceFailure
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.SearchBrandProductsRpcRequest.Caller
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.SearchBrandProductsClient
import com.faire.search.client.utils.RequestPaginationData
import com.faire.search.client.utils.ResponsePaginationData
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val REQUEST_ID = "returning-mini-shop"
private const val POST_SLOTTING_CANDIDATE_SET_ID = "returning-candidate-set"

@TagProductArea(ProductArea.PRODUCT_PAGE)
@ExtendWith(TestMetricsExtension::class)
internal class MiniShopNewSinceLastOrderFetcherTest {
    private val retailer = Token.generate<RETAILER>()
    private val brand = Token.generate<BRAND>()
    private val source = Token.generate<PRODUCT>()
    private val products = List(6) { Token.generate<PRODUCT>() }
    private val anchor = 1001L.toDateTime()
    private val search = mockk<SearchBrandProductsClient>()
    private lateinit var fetcher: MiniShopNewSinceLastOrderFetcher

    @BeforeEach
    fun setup() {
        Logger.addExternalLoggerFactory(TestWarningAppender.getFactory())
        TestWarningAppender.removeMessagesContaining("Buy Mode new-since-last-order search failed")
        fetcher = MiniShopNewSinceLastOrderFetcher(search)
    }

    @Test
    fun `old provider without filter acknowledgement hides and counts the carousel`() {
        stubSearch(products, applied = false)

        assertThat(fetcher.fetch(context(), anchor)).isNull()
        MetricAssert.assertThatMetric(MiniShopNewSinceFailedMetric)
            .withLabels(MiniShopNewSinceFailedMetric.Labels.REASON withValue MiniShopNewSinceFailure.FILTER_NOT_APPLIED)
            .hasCountOf(1)
    }

    @Test
    fun `search errors preserve throttled diagnostics and count each hidden carousel`() {
        val failure = IllegalStateException("unavailable")
        stubSearch(products, error = failure)

        assertThat(fetcher.fetch(context(), anchor)).isNull()
        assertThat(fetcher.fetch(context(), anchor)).isNull()
        MetricAssert.assertThatMetric(MiniShopNewSinceFailedMetric)
            .withLabels(MiniShopNewSinceFailedMetric.Labels.REASON withValue MiniShopNewSinceFailure.SEARCH_ERROR)
            .hasCountOf(2)
        val diagnostics = TestWarningAppender.takeLastEntriesContaining {
            it.message == "Buy Mode new-since-last-order search failed"
        }
        assertThat(diagnostics).hasSize(1)
        with(diagnostics.single()) {
            assertThat(throwable).isSameAs(failure)
            assertThat(metadata[CustomLogDetails.key("brandToken")]).isEqualTo(brand.id)
            assertThat(metadata[CustomLogDetails.key("productToken")]).isEqualTo(source.id)
            assertThat(metadata[CustomLogDetails.key("requestId")]).isEqualTo(REQUEST_ID)
        }
    }

    @Test
    fun `fewer than six distinct products after removing the PDP product hides without failure`() {
        stubSearch(products.take(5) + source)

        assertThat(fetcher.fetch(context(), anchor)).isNull()
        assertNoFailures()
    }

    @Test
    fun `accepted filter removes source duplicates and preserves ordered candidates and candidate set`() {
        stubSearch(listOf(source) + products + products.take(1))

        val result = fetcher.fetch(context(), anchor)!!

        with(result) {
            assertThat(productTokens).containsExactlyElementsOf(products)
            assertThat(postSlottingCandidateSetId).isEqualTo(POST_SLOTTING_CANDIDATE_SET_ID)
        }
    }

    private fun stubSearch(tokens: List<Token<PRODUCT>>, applied: Boolean = true, error: Exception? = null) {
        val call = every {
            search.searchBrandProducts(
                caller = Caller.MINI_SHOP_NEW_SINCE_LAST_ORDER,
                brandToken = brand,
                retailerToken = retailer,
                paginationData = RequestPaginationData(
                    pageNumber = 1,
                    pageSize = (MINI_SHOP_CAROUSEL_MAX_PRODUCTS + PDP_PRODUCT_EXCLUSION_CAPACITY).toLong(),
                ),
                requestId = REQUEST_ID,
                filterKeys = listOf("sorting:newest"),
                firstPurchasableAfter = anchor,
                sortByFirstPurchasableAt = true,
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL,
                    productContainerVariant = ProductContainerVariant.PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL_NEW_SINCE_LAST_ORDER,
                ),
            )
        }
        if (error != null) {
            call.throws(error)
        } else {
            call.returns(
                SearchBrandProductsClient.SearchBrandProductResponse(
                    productTokens = tokens,
                    paginationData = ResponsePaginationData(pageNumber = 1, pageSize = 30, pageCount = 1, totalResults = tokens.size.toLong()),
                    requestId = REQUEST_ID,
                    postSlottingCandidateSetId = POST_SLOTTING_CANDIDATE_SET_ID,
                    firstPurchasableFilterApplied = applied,
                ),
            )
        }
    }

    private fun assertNoFailures() {
        MetricAssert.assertThatMetric(MiniShopNewSinceFailedMetric)
            .withLabels(MiniShopNewSinceFailedMetric.Labels.REASON.withAnyValue).recordedNoMetrics()
    }

    private fun context(): LayoutCompilerContext {
        return object : UnimplementedLayoutCompilerContext() {
            override val retailerTokenOptional: Token<RETAILER> = this@MiniShopNewSinceLastOrderFetcherTest.retailer
            override val sessionData: SessionData = FakeRetailerSessionData(this@MiniShopNewSinceLastOrderFetcherTest.retailer)
            override val requestInformation: RequestInformation = mockk(relaxed = true)
        }.setLayoutBrand(LayoutBrand(token = brand.id))
            .setIdentifier(source.id)
            .setRequestId(REQUEST_ID)
            .setPlatform(LayoutElement.Platform.WEB)
    }
}
