package com.faire.shop_integration.authentication

import com.faire.brand.valuesegments.BrandHvhpFlagProvider
import com.faire.brand.valuesegments.BrandHvhpUnknownReadMetric
import com.faire.brand.valuesegments.BrandHvhpUnknownReadMetric.Labels
import com.faire.brand.valuesegments.BrandHvhpUnknownReadMetric.Reason
import com.faire.brand.valuesegments.FakeBrandHvhpFlagProvider
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.LogMetadataKeys.SESSION_AUTH_TYPE
import com.faire.core.logging.LogMetadataKeys.SESSION_BRAND_IS_HVHP
import com.faire.core.logging.LogMetadataKeys.SESSION_BRAND_TOKEN
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.persistence.Transactor
import io.mockk.mockk
import io.opentracing.mock.MockSpan
import io.opentracing.mock.MockTracer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.slf4j.MDC

@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
@ExtendWith(TestMetricsExtension::class)
internal class ShopIntegrationSessionLoggingHelperTest {
    private val transactor = mockk<Transactor>()
    private val tracer = MockTracer()
    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setUp() {
        tracer.reset()
        clearSessionMdc()
    }

    @AfterEach
    fun tearDown() {
        clearSessionMdc()
    }

    @Test
    fun `establishes the session untagged and counts the unknown read when the provider throws`() {
        val provider = FakeBrandHvhpFlagProvider(exception = IllegalStateException("hvhp lookup failed"))

        with(runHelper(provider)) {
            assertThat(mdc).isNull()
            assertThat(span).isNull()
            assertThat(brandTokenOnSession).isEqualTo(brandToken.id)
            assertThat(authType).isEqualTo("ShopifyJwtAuthentication")
        }
        assertThatMetric(BrandHvhpUnknownReadMetric)
            .withLabels(Labels.REASON withValue Reason.EXCEPTION)
            .hasCountOf(1)
    }

    @Test
    fun `establishes the session untagged and counts the unknown read when the provider has no answer`() {
        val provider = FakeBrandHvhpFlagProvider(result = null)

        with(runHelper(provider)) {
            assertThat(mdc).isNull()
            assertThat(span).isNull()
            assertThat(brandTokenOnSession).isEqualTo(brandToken.id)
            assertThat(authType).isEqualTo("ShopifyJwtAuthentication")
        }
        assertThatMetric(BrandHvhpUnknownReadMetric)
            .withLabels(Labels.REASON withValue Reason.NULL)
            .hasCountOf(1)
    }

    @Test
    fun `emits no tag and does not read when the service installs no HVHP source`() {
        val provider = FakeBrandHvhpFlagProvider(hasSource = false)

        with(runHelper(provider)) {
            assertThat(mdc).isNull()
            assertThat(span).isNull()
        }
        assertThat(provider.callCount).isEqualTo(0)
        assertThatMetric(BrandHvhpUnknownReadMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `tags the span and the MDC with true for an HVHP brand session`() {
        with(runHelper(FakeBrandHvhpFlagProvider(result = true))) {
            assertThat(mdc).isEqualTo("true")
            assertThat(span).isEqualTo("true")
        }
        assertThatMetric(BrandHvhpUnknownReadMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `tags the span and the MDC with false for a non-HVHP brand session`() {
        with(runHelper(FakeBrandHvhpFlagProvider(result = false))) {
            assertThat(mdc).isEqualTo("false")
            assertThat(span).isEqualTo("false")
        }
        assertThatMetric(BrandHvhpUnknownReadMetric).withAnyLabels().recordedNoMetrics()
    }

    private fun clearSessionMdc() {
        MDC.remove(SESSION_BRAND_IS_HVHP)
        MDC.remove(SESSION_BRAND_TOKEN)
        MDC.remove(SESSION_AUTH_TYPE)
    }

    private fun runHelper(provider: BrandHvhpFlagProvider): SessionOutcome {
        val helper = ShopIntegrationSessionLoggingHelper(transactor, tracer, provider)
        val span = tracer.buildSpan("shopify-jwt-session").start() as MockSpan

        return tracer.activateSpan(span).use {
            helper.addBrandSessionLoggingContext(
                brandToken = brandToken,
                brandLinkId = null,
            )
            SessionOutcome(
                mdc = MDC.get(SESSION_BRAND_IS_HVHP),
                span = span.tags()[SESSION_BRAND_IS_HVHP],
                brandTokenOnSession = MDC.get(SESSION_BRAND_TOKEN),
                authType = MDC.get(SESSION_AUTH_TYPE),
            )
        }
    }

    private data class SessionOutcome(
        val mdc: String?,
        val span: Any?,
        val brandTokenOnSession: String?,
        val authType: String?,
    )
}
