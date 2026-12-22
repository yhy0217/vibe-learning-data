package com.faire.search.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.proto.data.QueryProductsRequest
import com.faire.search.LayoutSDUISearchPageMetric
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@TagProductArea(ProductArea.LAYOUT_SERVICE)
@ExtendWith(TestMetricsExtension::class)
internal class ProductSearchSduiPageSizeValidatorTest {
    @Test
    fun `does nothing when the response page size matches the requested page size`() {
        ProductSearchSduiPageSizeValidator.validate(
            responseGridProductCount = 10,
            responsePageNumber = 0L,
            responsePageCount = 3L,
            queryProductsRequest = QueryProductsRequest(pageSize = 10L, isOneBasedPageNumber = false),
            sessionData = null,
            requestInformation = null,
        )

        assertThatMetric(LayoutSDUISearchPageMetric).recordedNoMetrics()
    }

    @Test
    fun `does nothing when results are empty`() {
        ProductSearchSduiPageSizeValidator.validate(
            responseGridProductCount = 0,
            responsePageNumber = 0L,
            responsePageCount = 0L,
            queryProductsRequest = QueryProductsRequest(pageSize = 10L, isOneBasedPageNumber = false),
            sessionData = null,
            requestInformation = null,
        )

        assertThatMetric(LayoutSDUISearchPageMetric).recordedNoMetrics()
    }

    @Test
    fun `does nothing when pagination data is missing`() {
        ProductSearchSduiPageSizeValidator.validate(
            responseGridProductCount = 0,
            responsePageNumber = null,
            responsePageCount = null,
            queryProductsRequest = QueryProductsRequest(pageSize = 10L, isOneBasedPageNumber = false),
            sessionData = null,
            requestInformation = null,
        )

        assertThatMetric(LayoutSDUISearchPageMetric).recordedNoMetrics()
    }

    @Test
    fun `does nothing on the last page with zero-based page numbers`() {
        ProductSearchSduiPageSizeValidator.validate(
            responseGridProductCount = 5,
            responsePageNumber = 2L,
            responsePageCount = 3L,
            queryProductsRequest = QueryProductsRequest(pageSize = 10L, isOneBasedPageNumber = false),
            sessionData = null,
            requestInformation = null,
        )

        assertThatMetric(LayoutSDUISearchPageMetric).recordedNoMetrics()
    }

    @Test
    fun `does nothing on the last page with one-based page numbers`() {
        ProductSearchSduiPageSizeValidator.validate(
            responseGridProductCount = 5,
            responsePageNumber = 3L,
            responsePageCount = 3L,
            queryProductsRequest = QueryProductsRequest(pageSize = 10L, isOneBasedPageNumber = true),
            sessionData = null,
            requestInformation = null,
        )

        assertThatMetric(LayoutSDUISearchPageMetric).recordedNoMetrics()
    }

    @Test
    fun `logs a retrieval error for a short non-last page with zero-based page numbers`() {
        ProductSearchSduiPageSizeValidator.validate(
            responseGridProductCount = 5,
            responsePageNumber = 1L,
            responsePageCount = 3L,
            queryProductsRequest = QueryProductsRequest(pageSize = 10L, isOneBasedPageNumber = false),
            sessionData = null,
            requestInformation = null,
        )

        assertThatMetric(LayoutSDUISearchPageMetric)
            .withLabels(
                LayoutSDUISearchPageMetric.Labels.ERROR_STAGE withValue
                    LayoutSDUISearchPageMetric.FormatErrorStage.RETRIEVAL,
            )
            .hasCountOf(1)
    }

    @Test
    fun `logs a retrieval error for a short non-last page with one-based page numbers`() {
        ProductSearchSduiPageSizeValidator.validate(
            responseGridProductCount = 5,
            responsePageNumber = 2L,
            responsePageCount = 3L,
            queryProductsRequest = QueryProductsRequest(pageSize = 10L, isOneBasedPageNumber = true),
            sessionData = null,
            requestInformation = null,
        )

        assertThatMetric(LayoutSDUISearchPageMetric)
            .withLabels(
                LayoutSDUISearchPageMetric.Labels.ERROR_STAGE withValue
                    LayoutSDUISearchPageMetric.FormatErrorStage.RETRIEVAL,
            )
            .hasCountOf(1)
    }
}
