package com.faire.misk.logging

import com.faire.brand.valuesegments.BrandHvhpUnknownReadMetric
import com.faire.brand.valuesegments.BrandHvhpUnknownReadMetric.Labels
import com.faire.brand.valuesegments.BrandHvhpUnknownReadMetric.Reason
import com.faire.brand.valuesegments.FakeBrandHvhpFlagProvider
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.LogMetadataKeys.SESSION_BRAND_IS_HVHP
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.RobotSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import io.mockk.mockk
import io.opentracing.mock.MockSpan
import io.opentracing.mock.MockTracer
import misk.Action
import misk.asAction
import misk.web.DispatchMechanism
import misk.web.HttpCall
import misk.web.NetworkChain
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.slf4j.MDC

@TagProductArea(ProductArea.SESSIONS)
@ExtendWith(TestMetricsExtension::class)
internal class UserSessionsLoggingContextInterceptorBrandHvhpTagTest {
    private val tracer = MockTracer()
    private val sessionDataProvider = StubSessionDataProvider()
    private val brandHvhpFlagProvider = FakeBrandHvhpFlagProvider()
    private val factory = UserSessionsLoggingContextInterceptor.Factory(
        sessionDataProvider,
        tracer,
        brandHvhpFlagProvider,
    )

    @BeforeEach
    fun setUp() {
        MDC.remove(SESSION_BRAND_IS_HVHP)
    }

    @Test
    fun `stamps the provider's true answer on the span and the MDC for a brand session`() {
        brandHvhpFlagProvider.result = true
        sessionDataProvider.sessionData = brandSession()

        with(intercept()) {
            assertThat(mdc).isEqualTo("true")
            assertThat(span).isEqualTo("true")
            assertThat(chainProceeded).isTrue()
        }
        assertThatMetric(BrandHvhpUnknownReadMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `stamps false on the span and the MDC for a brand the source does not classify as HVHP`() {
        brandHvhpFlagProvider.result = false
        sessionDataProvider.sessionData = brandSession()

        with(intercept()) {
            assertThat(mdc).isEqualTo("false")
            assertThat(span).isEqualTo("false")
        }
        assertThatMetric(BrandHvhpUnknownReadMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `emits no tag and does not read when the service installs no HVHP source`() {
        brandHvhpFlagProvider.hasSource = false
        brandHvhpFlagProvider.result = true
        sessionDataProvider.sessionData = brandSession()

        with(intercept()) {
            assertThat(mdc).isNull()
            assertThat(span).isNull()
            assertThat(chainProceeded).isTrue()
        }
        assertThat(brandHvhpFlagProvider.callCount).isEqualTo(0)
        assertThatMetric(BrandHvhpUnknownReadMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `serves the request untagged and counts the unknown read when the provider throws`() {
        brandHvhpFlagProvider.exception = IllegalStateException("hvhp lookup failed")
        sessionDataProvider.sessionData = brandSession()

        with(intercept()) {
            assertThat(chainProceeded).isTrue()
            assertThat(mdc).isNull()
            assertThat(span).isNull()
        }
        assertThatMetric(BrandHvhpUnknownReadMetric)
            .withLabels(Labels.REASON withValue Reason.EXCEPTION)
            .hasCountOf(1)
    }

    @Test
    fun `emits no tag and does not read for a session that carries no brand`() {
        brandHvhpFlagProvider.result = true
        sessionDataProvider.sessionData = RobotSessionData()

        with(intercept()) {
            assertThat(mdc).isNull()
            assertThat(span).isNull()
        }
        assertThat(brandHvhpFlagProvider.callCount).isEqualTo(0)
        assertThatMetric(BrandHvhpUnknownReadMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `emits no tag and does not read when the request carries no session`() {
        brandHvhpFlagProvider.result = true
        sessionDataProvider.sessionData = null

        with(intercept()) {
            assertThat(mdc).isNull()
            assertThat(span).isNull()
            assertThat(chainProceeded).isTrue()
        }
        assertThat(brandHvhpFlagProvider.callCount).isEqualTo(0)
        assertThatMetric(BrandHvhpUnknownReadMetric).withAnyLabels().recordedNoMetrics()
    }

    private fun intercept(): TagOutcome {
        val action = BrandAction::brandEndpoint.asAction(DispatchMechanism.GET)
        val interceptor = factory.create(action)!!
        val chain = RecordingNetworkChain(action)
        val span = tracer.buildSpan("unit-test-request").start() as MockSpan

        tracer.activateSpan(span).use {
            interceptor.intercept(chain)
        }

        return TagOutcome(
            mdc = MDC.get(SESSION_BRAND_IS_HVHP),
            span = span.tags()[SESSION_BRAND_IS_HVHP],
            chainProceeded = chain.proceeded,
        )
    }

    private fun brandSession(): SessionData = BrandSessionStub(Token.generate())

    private data class TagOutcome(
        val mdc: String?,
        val span: Any?,
        val chainProceeded: Boolean,
    )
}

private class BrandAction {
    @UserSession(allowedRoles = [UserRole.MAKER])
    fun brandEndpoint(): String = "hello"
}

private class RecordingNetworkChain(
    override val action: Action,
) : NetworkChain {
    var proceeded: Boolean = false
        private set

    override val httpCall: HttpCall = mockk(relaxed = true)
    override val webAction: WebAction = mockk(relaxed = true)

    override fun proceed(httpCall: HttpCall) {
        proceeded = true
    }
}

/**
 * A session carrying a brand token, and nothing else this test needs.
 *
 * The brand token is the only field the HVHP tag reads. Delegating the other twenty to a real [SessionData] keeps
 * this test from hand-rolling the whole interface and from drifting when that interface grows.
 */
private class BrandSessionStub(
    override val brandToken: Token<BRAND>,
) : SessionData by RobotSessionData() {
    override val brandTokenString: String
        get() = brandToken.id
}

private class StubSessionDataProvider : SessionDataProvider {
    var sessionData: SessionData? = null

    override fun get(): SessionData? = sessionData

    override fun getOrThrow(): SessionData = sessionData!!
}
