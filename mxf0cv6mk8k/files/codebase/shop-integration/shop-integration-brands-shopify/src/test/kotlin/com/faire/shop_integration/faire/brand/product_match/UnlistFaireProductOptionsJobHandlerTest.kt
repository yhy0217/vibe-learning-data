package com.faire.shop_integration.faire.brand.product_match

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
@ExtendWith(TestMetricsExtension::class)
internal class UnlistFaireProductOptionsJobHandlerTest {
    private val catalogsServiceClient = mockk<CatalogsServiceClient>(relaxed = true)

    private val handler = UnlistFaireProductOptionsJobHandler(catalogsServiceClient = catalogsServiceClient)

    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()

    @Test
    fun `records how many faire product options were unlisted for the product`() {
        val optionTokens = setOf(Token.generate<PRODUCT_OPTION>(), Token.generate<PRODUCT_OPTION>())

        val jobRun = handler.handle(
            UnlistFaireProductOptionsJob(
                identifierToken = productToken,
                brandToken = brandToken,
                productOptionTokens = optionTokens,
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThatMetric(FaireProductOptionsUnlistedMetric).withAnyLabels().hasCountOf(optionTokens.size)
    }

    @Test
    fun `skips the job when it carries no product options`() {
        val jobRun = handler.handle(
            UnlistFaireProductOptionsJob(
                identifierToken = productToken,
                brandToken = brandToken,
                productOptionTokens = setOf(),
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThatMetric(FaireProductOptionsUnlistedMetric).withAnyLabels().recordedNoMetrics()
    }
}
