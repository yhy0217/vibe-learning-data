package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.data.Image
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CHART_URL = "https://example.com/size-chart.png"

/**
 * Locks the parity contract with the monolith `com.faire.pdp.producers.BrandSizeChartProducer`:
 * the produced [Image] carries only the active size chart's url, and every path that yields no url
 * (no chart, no active chart, redacted url) produces `null` rather than an empty [Image].
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class BrandSizeChartProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var brandSizeChartProducer: BrandSizeChartProducer

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `produces an image carrying only the active size chart url`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrandSizeChart(brandToken = brandToken, documentUrl = CHART_URL)

        assertThat(brandSizeChartProducer.produces(brandToken)).isEqualTo(Image(url = CHART_URL))
    }

    @Test
    fun `produces null when the brand has no size chart at all`() {
        assertThat(brandSizeChartProducer.produces(Token.generate())).isNull()
    }

    @Test
    fun `produces null when the brand's only size chart is inactive`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrandSizeChart(
            brandToken = brandToken,
            documentUrl = CHART_URL,
            active = false,
        )

        assertThat(brandSizeChartProducer.produces(brandToken)).isNull()
    }

    @Test
    fun `produces the url of the single active chart when the brand has several charts`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrandSizeChart(
            brandToken = brandToken,
            documentUrl = "https://example.com/superseded-1.png",
            active = false,
        )
        testSetupHelper.createBrandSizeChart(
            brandToken = brandToken,
            documentUrl = "https://example.com/superseded-2.png",
            active = false,
        )
        testSetupHelper.createBrandSizeChart(brandToken = brandToken, documentUrl = CHART_URL)

        assertThat(brandSizeChartProducer.produces(brandToken)).isEqualTo(Image(url = CHART_URL))
    }

    @Test
    fun `produces null when the active size chart url has been redacted away`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrandSizeChart(brandToken = brandToken, documentUrl = null)

        assertThat(brandSizeChartProducer.produces(brandToken)).isNull()
    }

    @Test
    fun `produces charts scoped to the requested brand`() {
        val brandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()
        testSetupHelper.createBrandSizeChart(brandToken = brandToken, documentUrl = CHART_URL)
        testSetupHelper.createBrandSizeChart(
            brandToken = otherBrandToken,
            documentUrl = "https://example.com/other-brand.png",
        )

        assertThat(brandSizeChartProducer.produces(brandToken)).isEqualTo(Image(url = CHART_URL))
    }
}
