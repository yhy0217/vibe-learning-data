package com.faire.layout.replication

import com.faire.brand.BrandSizeChartEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SIZE_CHART
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.BrandSizeChartQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandSizeChartEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `consuming an active event makes the url queryable for the brand`() {
        val brandToken = Token.generate<BRAND>()

        eventBus.simulatePublish(
            BrandSizeChartEvent(
                token = Token.generate<BRAND_SIZE_CHART>(),
                version = 1L,
                brandToken = brandToken,
                documentUrl = "https://example.com/chart.png",
                active = true,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(BrandSizeChartQueries.getUrlForBrand(session, brandToken))
                .isEqualTo("https://example.com/chart.png")
        }
    }

    @Test
    fun `consuming an update creates a new active chart alongside the deactivated one`() {
        val brandToken = Token.generate<BRAND>()

        eventBus.simulatePublish(
            BrandSizeChartEvent(
                token = Token.generate<BRAND_SIZE_CHART>(),
                version = 1L,
                brandToken = brandToken,
                documentUrl = "https://example.com/chart-1.png",
                active = false,
            ),
        )
        eventBus.simulatePublish(
            BrandSizeChartEvent(
                token = Token.generate<BRAND_SIZE_CHART>(),
                version = 1L,
                brandToken = brandToken,
                documentUrl = "https://example.com/chart-2.png",
                active = true,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(BrandSizeChartQueries.getUrlForBrand(session, brandToken))
                .isEqualTo("https://example.com/chart-2.png")
        }
    }

    @Test
    fun `no active chart for the brand returns null`() {
        val brandToken = Token.generate<BRAND>()

        eventBus.simulatePublish(
            BrandSizeChartEvent(
                token = Token.generate<BRAND_SIZE_CHART>(),
                version = 1L,
                brandToken = brandToken,
                documentUrl = "https://example.com/chart.png",
                active = false,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(BrandSizeChartQueries.getUrlForBrand(session, brandToken)).isNull()
        }
    }
}
