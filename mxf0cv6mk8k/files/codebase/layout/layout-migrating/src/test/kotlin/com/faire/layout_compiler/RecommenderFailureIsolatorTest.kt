package com.faire.layout_compiler

import com.faire.api.ApiException
import com.faire.api.RuntimeTimeoutException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.ApiError
import com.faire.proto.data.Component
import com.squareup.wire.GrpcException
import com.squareup.wire.GrpcStatus
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeoutException

private const val RECOMMENDER_CLASS_NAME = "TestRecommender"

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
@ExtendWith(TestMetricsExtension::class)
internal class RecommenderFailureIsolatorTest {
    @Test
    fun `returns the block result without recording a failure`() {
        val result = RecommenderFailureIsolator.runOrNull(RECOMMENDER_CLASS_NAME, RecommenderStep.UPDATE) { "ok" }

        assertThat(result).isEqualTo("ok")
        assertThatMetric(RecommenderFailureMetric)
            .withLabelsFrom(ProductArea.RETAILER_LAYOUT_ELEMENTS)
            .withLabels(
                RecommenderFailureMetric.Labels.STEP withValue RecommenderStep.UPDATE,
                RecommenderFailureMetric.Labels.RECOMMENDER_CLASS_NAME withValue RECOMMENDER_CLASS_NAME,
            )
            .recordedNoMetrics()
    }

    @Test
    fun `records the product area of the failing recommender`() {
        val result = RecommenderFailureIsolator.runOrNull<String>(
            RECOMMENDER_CLASS_NAME,
            RecommenderStep.UPDATE,
            IsolatorTaggedRecommender(),
        ) { error("boom") }

        assertThat(result).isNull()
        assertFailureCount(ProductArea.SEO)
    }

    @Test
    fun `falls back to the default product area when the recommender is untagged`() {
        RecommenderFailureIsolator.runOrNull<String>(
            RECOMMENDER_CLASS_NAME,
            RecommenderStep.UPDATE,
            IsolatorUntaggedRecommender(),
        ) { error("boom") }

        assertFailureCount(ProductArea.RETAILER_LAYOUT_ELEMENTS)
    }

    @Test
    fun `falls back to the default product area when there is no recommender`() {
        RecommenderFailureIsolator.runOrNull<String>(
            recommenderClassName = null,
            step = RecommenderStep.RECOMMENDER_DATA_DESERIALIZE,
        ) { error("boom") }

        assertFailureCount(
            productArea = ProductArea.RETAILER_LAYOUT_ELEMENTS,
            recommenderClassName = "unknown",
            step = RecommenderStep.RECOMMENDER_DATA_DESERIALIZE,
        )
    }

    @Test
    fun `records the explicit product area over the recommender's product area`() {
        val result = RecommenderFailureIsolator.runOrNull<String>(
            RECOMMENDER_CLASS_NAME,
            RecommenderStep.RENDER_PRODUCT_TILES,
            IsolatorTaggedRecommender(),
            ProductArea.PRODUCT_TILE,
        ) { error("boom") }

        assertThat(result).isNull()
        assertFailureCount(ProductArea.PRODUCT_TILE, step = RecommenderStep.RENDER_PRODUCT_TILES)
    }

    @Test
    fun `records the explicit product area when there is no recommender`() {
        RecommenderFailureIsolator.runOrNull<String>(
            recommenderClassName = RECOMMENDER_CLASS_NAME,
            step = RecommenderStep.RENDER_PRODUCT_TILES,
            productArea = ProductArea.PRODUCT_TILE,
        ) { error("boom") }

        assertFailureCount(ProductArea.PRODUCT_TILE, step = RecommenderStep.RENDER_PRODUCT_TILES)
    }

    @ParameterizedTest
    @MethodSource("transientInfraFailureExceptions")
    fun `does not record a failure for a transient infra failure`(exception: Throwable) {
        val result = RecommenderFailureIsolator.runOrNull<String>(
            RECOMMENDER_CLASS_NAME,
            RecommenderStep.UPDATE,
            IsolatorTaggedRecommender(),
        ) { throw exception }

        assertThat(result).isNull()
        assertThatMetric(RecommenderFailureMetric)
            .withLabelsFrom(ProductArea.SEO)
            .withLabels(
                RecommenderFailureMetric.Labels.STEP withValue RecommenderStep.UPDATE,
                RecommenderFailureMetric.Labels.RECOMMENDER_CLASS_NAME withValue RECOMMENDER_CLASS_NAME,
            )
            .recordedNoMetrics()
    }

    @Test
    fun `records a failure for a transient-type exception during data deserialize`() {
        val result = RecommenderFailureIsolator.runOrNull<String>(
            RECOMMENDER_CLASS_NAME,
            RecommenderStep.RECOMMENDER_DATA_DESERIALIZE,
            IsolatorTaggedRecommender(),
        ) { throw TimeoutException("timed out") }

        assertThat(result).isNull()
        assertFailureCount(ProductArea.SEO, step = RecommenderStep.RECOMMENDER_DATA_DESERIALIZE)
    }

    @Test
    fun `does not record a failure for an overload status code nested under an unrelated wrapper`() {
        val result = RecommenderFailureIsolator.runOrNull<String>(
            RECOMMENDER_CLASS_NAME,
            RecommenderStep.UPDATE,
            IsolatorTaggedRecommender(),
        ) { throw ExecutionException(ApiException.serviceUnavailable("overloaded")) }

        assertThat(result).isNull()
        assertThatMetric(RecommenderFailureMetric)
            .withLabelsFrom(ProductArea.SEO)
            .withLabels(
                RecommenderFailureMetric.Labels.STEP withValue RecommenderStep.UPDATE,
                RecommenderFailureMetric.Labels.RECOMMENDER_CLASS_NAME withValue RECOMMENDER_CLASS_NAME,
            )
            .recordedNoMetrics()
    }

    @Test
    fun `records a failure when the decoded ApiError has no status code`() {
        val result = RecommenderFailureIsolator.runOrNull<String>(
            RECOMMENDER_CLASS_NAME,
            RecommenderStep.UPDATE,
            IsolatorTaggedRecommender(),
        ) { throw ApiException.internalServiceException(ApiError(message = "no status code")) }

        assertThat(result).isNull()
        assertFailureCount(ProductArea.SEO)
    }

    @Test
    fun `recommender product area comes from its tag annotation`() {
        assertThat(IsolatorTaggedRecommender().getRecommenderProductArea()).isEqualTo(ProductArea.SEO)
    }

    @Test
    fun `recommender product area defaults to retailer layout elements when the class is untagged`() {
        assertThat(IsolatorUntaggedRecommender().getRecommenderProductArea())
            .isEqualTo(ProductArea.RETAILER_LAYOUT_ELEMENTS)
    }

    private fun assertFailureCount(
        productArea: ProductArea,
        expectedCount: Int = 1,
        recommenderClassName: String = RECOMMENDER_CLASS_NAME,
        step: RecommenderStep = RecommenderStep.UPDATE,
    ) {
        assertThatMetric(RecommenderFailureMetric)
            .withLabelsFrom(productArea)
            .withLabels(
                RecommenderFailureMetric.Labels.STEP withValue step,
                RecommenderFailureMetric.Labels.RECOMMENDER_CLASS_NAME withValue recommenderClassName,
            )
            .hasCountOf(expectedCount)
    }

    companion object {
        @JvmStatic
        fun transientInfraFailureExceptions(): List<Throwable> = listOf(
            ApiException.loadShedding("overloaded"),
            ApiException.serviceUnavailable("overloaded"),
            ApiException.siteIsOverloaded("overloaded"),
            ApiException.tooManyRequests("overloaded"),
            ApiException.gatewayTimeout("overloaded"),
            GrpcException(GrpcStatus.UNAVAILABLE, "overloaded"),
            GrpcException(GrpcStatus.RESOURCE_EXHAUSTED, "overloaded"),
            GrpcException(GrpcStatus.DEADLINE_EXCEEDED, "overloaded"),
            ApiException.internalServiceException(
                ApiError(statusCode = ApiException.loadShedding(null).statusCode, message = "Service is overloaded."),
            ),
            RuntimeTimeoutException("request deadline is already exceeded"),
            TimeoutException("timed out"),
        )
    }
}

@TagProductArea(ProductArea.SEO)
private class IsolatorTaggedRecommender : IsolatorTestRecommender()

private class IsolatorUntaggedRecommender : IsolatorTestRecommender()

private abstract class IsolatorTestRecommender : ComponentRecommender<RecommenderSeed, RecommenderSeed> {
    override fun generate(context: LayoutCalculatorContext, identifier: String): List<RecommenderSeed>? = null

    override fun update(context: LayoutCompilerContext, data: RecommenderSeed): RecommenderSeed? = data

    override fun convert(
        context: LayoutCompilerContext,
        data: RecommenderSeed,
        batch: TileBatch,
    ): List<Component> = listOf()
}
