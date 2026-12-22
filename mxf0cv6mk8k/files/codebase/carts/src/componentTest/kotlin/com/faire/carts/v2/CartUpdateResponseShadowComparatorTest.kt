package com.faire.carts.v2

import com.faire.carts.CartSetting
import com.faire.carts.CartSetting.ENABLE_CART_UPDATE_RESPONSE_SHADOW_COMPARISON_261124
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequestFixture
import com.faire.carts.metrics.CartUpdateResponseShadowComparisonMetric
import com.faire.carts.metrics.CartUpdateResponseShadowComparisonMetric.Result
import com.faire.carts.producers.CartInformationProducer.CartInformation
import com.faire.carts.producers.CartUpdateResponseGraph
import com.faire.common.Token
import com.faire.core.executors.FaireExecutorsModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.MetricAssert.CounterAssert
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClockModule
import com.faire.metrics.NoOpMetricsModule
import com.faire.misk.logging.MinimalTestLoggingModule
import com.faire.producers.migrations.TestProducerMigrationModule
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.CartItemV2
import com.faire.proto.data.CartCollaborator
import com.faire.proto.data.CollaborationInfo
import com.faire.settings.FakeSettings
import com.faire.settings.SettingsMutator
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
@ExtendWith(TestMetricsExtension::class)
internal class CartUpdateResponseShadowComparatorTest {
    private val cartRetailer = mockk<CartRetailer>()
    private val validatedGetCartRequest = ValidatedGetCartRequestFixture.create()
    private val cartItem = CartItemV2(token = "ci_served", quantity = 2)
    private val brandCart = BrandCartV2(
        brandToken = "b_served",
        brandName = "Served",
        cartItems = mapOf("ci_served" to cartItem),
    )
    private val fetchedCartInformation = CartInformation(
        brandCartsV2 = listOf(brandCart),
        cartStats = null,
        cartToken = Token.generate(),
        nextCursor = null,
    )
    private val cartFetcher = FakeCartFetcher(fetchedCartInformation)
    private val responseGraph = FakeCartUpdateResponseGraph()

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(MinimalTestLoggingModule)
            install(TestClockModule())
            install(FaireExecutorsModule())
            install(NoOpMetricsModule)
            install(TestProducerMigrationModule)
            install(FakeSettings.createModule(definitions = setOf(CartSetting)))
            bind<CartFetcher>().toInstance(cartFetcher)
            bind<CartUpdateResponseGraph>().toInstance(responseGraph)
        }
    }

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var comparator: CartUpdateResponseShadowComparator

    @Test
    fun `returns the cart fetch without building the response graph when the request is not sampled`() {
        settingsMutator.writeSingleValue(ENABLE_CART_UPDATE_RESPONSE_SHADOW_COMPARISON_261124, false)
        responseGraph.result = { fetchedCartInformation.copy(nextCursor = "next") }

        assertThat(comparator.getCartInformation(cartRetailer, validatedGetCartRequest)).isSameAs(fetchedCartInformation)

        assertThat(responseGraph.calls).isEqualTo(0)
        assertThat(TestErrorAppender.takeMessages()).isEmpty()
        MetricAssert.assertThatMetric(CartUpdateResponseShadowComparisonMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `records a match when the response graph builds the same cart information`() {
        settingsMutator.writeSingleValue(ENABLE_CART_UPDATE_RESPONSE_SHADOW_COMPARISON_261124, true)
        responseGraph.result = { fetchedCartInformation.copy() }

        assertThat(comparator.getCartInformation(cartRetailer, validatedGetCartRequest)).isSameAs(fetchedCartInformation)

        assertThat(responseGraph.calls).isEqualTo(1)
        assertThat(TestErrorAppender.takeMessages()).isEmpty()
        assertThatResult(Result.MATCH).hasCountOf(1)
        assertThatResult(Result.MISMATCH).recordedNoMetrics()
    }

    @Test
    fun `records a mismatch and logs each mismatched field`() {
        settingsMutator.writeSingleValue(ENABLE_CART_UPDATE_RESPONSE_SHADOW_COMPARISON_261124, true)
        responseGraph.result = { fetchedCartInformation.copy(nextCursor = "next") }

        assertThat(comparator.getCartInformation(cartRetailer, validatedGetCartRequest)).isSameAs(fetchedCartInformation)

        val entry = TestErrorAppender.takeEntries().single()
        assertThat(entry.message).isEqualTo("Cart update response shadow mismatch on nextCursor")
        assertThat(entry.metadata).containsAllEntriesOf(
            mapOf(
                "cartToken" to fetchedCartInformation.cartToken.id,
                "field" to "nextCursor",
                "realAction" to CartUpdateResponseShadowComparator.CART_FETCHER_ACTION,
                "shadowAction" to CartUpdateResponseShadowComparator.RESPONSE_GRAPH_ACTION,
            ),
        )
        assertThatResult(Result.MISMATCH).hasCountOf(1)
        assertThatResult(Result.MATCH).recordedNoMetrics()
    }

    @Test
    fun `records collaborators only without logging when only brand cart collaborators differ`() {
        settingsMutator.writeSingleValue(ENABLE_CART_UPDATE_RESPONSE_SHADOW_COMPARISON_261124, true)
        val collaborator = CartCollaborator(userToken = "u_collaborator")
        responseGraph.result = {
            fetchedCartInformation.copy(
                brandCartsV2 = listOf(
                    brandCart.copy(
                        collaborators = listOf(collaborator),
                        collaborationInfo = CollaborationInfo(primaryCartCollaborator = collaborator),
                    ),
                ),
            )
        }

        assertThat(comparator.getCartInformation(cartRetailer, validatedGetCartRequest)).isSameAs(fetchedCartInformation)

        assertThat(TestErrorAppender.takeMessages()).isEmpty()
        assertThatResult(Result.COLLABORATORS_ONLY).hasCountOf(1)
        assertThatResult(Result.MATCH).recordedNoMetrics()
        assertThatResult(Result.MISMATCH).recordedNoMetrics()
    }

    @Test
    fun `records and logs a mismatch when the shadow is missing a served collaborator`() {
        settingsMutator.writeSingleValue(ENABLE_CART_UPDATE_RESPONSE_SHADOW_COMPARISON_261124, true)
        val servedCartInformation = fetchedCartInformation.copy(
            brandCartsV2 = listOf(brandCart.copy(collaborators = listOf(CartCollaborator(userToken = "u_served")))),
        )
        cartFetcher.cartInformation = servedCartInformation
        responseGraph.result = { fetchedCartInformation }

        assertThat(comparator.getCartInformation(cartRetailer, validatedGetCartRequest)).isSameAs(servedCartInformation)

        val entry = TestErrorAppender.takeEntries().single()
        assertThat(entry.message).isEqualTo("Cart update response shadow mismatch on brandCartsV2")
        assertThat(entry.metadata).containsAllEntriesOf(
            mapOf(CartUpdateResponseShadowComparator.BRAND_CART_PATHS_METADATA_KEY to "collaborators"),
        )
        assertThatResult(Result.MISMATCH).hasCountOf(1)
        assertThatResult(Result.COLLABORATORS_ONLY).recordedNoMetrics()
    }

    @Test
    fun `logs the mismatched brand cart paths when brand carts differ`() {
        settingsMutator.writeSingleValue(ENABLE_CART_UPDATE_RESPONSE_SHADOW_COMPARISON_261124, true)
        responseGraph.result = {
            fetchedCartInformation.copy(
                brandCartsV2 = listOf(
                    brandCart.copy(
                        brandName = "Shadow",
                        cartItems = mapOf("ci_served" to cartItem.copy(quantity = 3)),
                        collaborators = listOf(CartCollaborator(userToken = "u_collaborator")),
                    ),
                ),
            )
        }

        assertThat(comparator.getCartInformation(cartRetailer, validatedGetCartRequest)).isSameAs(fetchedCartInformation)

        val entry = TestErrorAppender.takeEntries().single()
        assertThat(entry.message).isEqualTo("Cart update response shadow mismatch on brandCartsV2")
        assertThat(entry.metadata).containsAllEntriesOf(
            mapOf(
                "field" to "brandCartsV2",
                CartUpdateResponseShadowComparator.BRAND_CART_PATHS_METADATA_KEY to
                    "brandName,cartItems[ci_served].quantity",
            ),
        )
        assertThatResult(Result.MISMATCH).hasCountOf(1)
        assertThatResult(Result.COLLABORATORS_ONLY).recordedNoMetrics()
    }

    @Test
    fun `logs a response graph failure and still returns the cart fetch`() {
        settingsMutator.writeSingleValue(ENABLE_CART_UPDATE_RESPONSE_SHADOW_COMPARISON_261124, true)
        responseGraph.result = { throw IllegalStateException("boom") }

        assertThat(comparator.getCartInformation(cartRetailer, validatedGetCartRequest)).isSameAs(fetchedCartInformation)

        val entry = TestErrorAppender.takeEntries().single()
        assertThat(entry.message).isEqualTo("Producer shadow read failed at shadow_action stage")
        assertThat(entry.throwable).hasMessage("boom")
        MetricAssert.assertThatMetric(CartUpdateResponseShadowComparisonMetric).withAnyLabels().recordedNoMetrics()
    }

    private fun assertThatResult(result: Result): CounterAssert<CartUpdateResponseShadowComparisonMetric, Long> =
        MetricAssert.assertThatMetric(CartUpdateResponseShadowComparisonMetric)
            .withLabels(CartUpdateResponseShadowComparisonMetric.Labels.RESULT withValue result)

    private class FakeCartFetcher(var cartInformation: CartInformation) : CartFetcher {
        override fun getCartInformation(
            retailer: CartRetailer,
            validatedGetCartRequest: ValidatedGetCartRequest,
            includeEmptyBrandCarts: Boolean,
        ): CartInformation = cartInformation
    }

    private class FakeCartUpdateResponseGraph : CartUpdateResponseGraph {
        var result: () -> CartInformation = { error("No response graph result configured") }
        var calls = 0

        override fun produces(
            cartRetailer: CartRetailer,
            validatedGetCartRequest: ValidatedGetCartRequest,
            includeEmptyBrandCarts: Boolean,
        ): CartInformation {
            calls++
            return result()
        }
    }
}
