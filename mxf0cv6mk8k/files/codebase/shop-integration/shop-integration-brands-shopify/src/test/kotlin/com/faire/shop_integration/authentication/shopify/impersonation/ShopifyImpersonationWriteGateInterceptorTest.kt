package com.faire.shop_integration.authentication.shopify.impersonation

import com.faire.api.isForbidden
import com.faire.api.isIllegalStateException
import com.faire.api.isIncorrectWriteModeException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.TokenType.USER
import com.faire.common.toDateTime
import com.faire.core.context.WriteModeHelper
import com.faire.core.env.Env
import com.faire.core.env.RealEnv
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.shop_integration.authentication.shopify.impersonation.audit.ShopifyImpersonationAuditRecords
import com.faire.shop_integration.authentication.shopify.impersonation.audit.ShopifyImpersonationEvent
import com.faire.shop_integration.authentication.shopify.impersonation.audit.ShopifyImpersonationEventRecorder
import com.faire.shop_integration.authentication.shopify.impersonation.audit.ShopifyImpersonationWriteAuditRecorder
import com.faire.shop_integration.web.NonMutatingForShopifyImpersonation
import com.faire.shop_integration.web.ShopifySalesChannelAppScoping
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.writemode.WriteMode
import com.faire.writemode.WriteMode.WRITE_MODE_RO
import com.faire.writemode.WriteMode.WRITE_MODE_RW
import io.mockk.every
import io.mockk.mockk
import misk.ApplicationInterceptor
import misk.Chain
import misk.asAction
import misk.web.DispatchMechanism
import misk.web.Get
import misk.web.HttpCall
import misk.web.Post
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.Date
import kotlin.reflect.KFunction
import com.faire.shop_integration.proto.ShopifyImpersonationEvent as ShopifyImpersonationEventProto

private const val AUDIENCE = "shopify-app-client-id"
private const val SESSION_ID = "impersonation-gate-session-id"
private const val JWT_ID = "impersonation-gate-jwt-id"
private const val OCCURRED_AT_MILLIS = 1_700_000_000_000L
private const val PROBE_RESULT = "probe-result"
private const val PROBE_FAILURE_MESSAGE = "probe write failed"
private const val READ_ONLY_MESSAGE = "Shopify impersonation session is read-only"
private const val UNAUDITABLE_INTENT_MESSAGE = "Shopify impersonation WRITE_INTENT cannot be audited"
private const val WRITE_DETAIL = "WriteGateProbeAction.write"
private const val OTHER_WRITE_DETAIL = "WriteGateProbeAction.otherWrite"

/**
 * The gate's own decisions: which actions it governs, what it clamps, what it blocks, and the audit pair it leaves
 * behind. [WriteGateProbeAction] is deliberately not a `WebAction`, so the annotation scanners that run in this same
 * test target — [NonMutatingForShopifyImpersonationSnapshotTest] and [ScopedWriteActionCoverageTest] — do not mistake
 * the probe endpoints for production surface.
 */
@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifyImpersonationWriteGateInterceptorTest {
    private val clock = TestClock()
    private val firehoseClient = FakeKinesisFirehoseClient()
    private val asyncEvents = mutableListOf<ShopifyImpersonationEvent>()
    private val contextHolder = ImpersonationContextHolder()
    private val impersonationContextHolder = mockk<ActionScopedOptional<ImpersonationContextHolder>>()
    private val writeModeHelper = mockk<WriteModeHelper>()
    private val brandToken: Token<BRAND> = Token.generate()
    private val actorToken: Token<USER> = Token.generate()
    private val posLinkId: String = Token.generate<RETAILER_POS_LINK>().id

    /** The write mode the gate has clamped the current call to, as an action body would observe it. */
    private var writeModeInScope: WriteMode? = null

    /** One entry per probe body that ran, carrying the clamp it saw. */
    private val writeModesObservedByTheAction = mutableListOf<WriteMode?>()

    private val factory = ShopifyImpersonationWriteGateInterceptor.Factory(
        impersonationContextHolder = impersonationContextHolder,
        writeModeHelper = writeModeHelper,
        writeAuditRecorder = ShopifyImpersonationWriteAuditRecorder(
            eventRecorder = ShopifyImpersonationEventRecorder(
                kinesisFirehoseClient = firehoseClient,
                env = RealEnv.create(Env.TEST),
                disabledStreams = { listOf() },
                emitAndAwaitAck = ShopifyImpersonationAuditRecords.acknowledgedBy(firehoseClient),
                emitAsync = { asyncEvents.add(it) },
            ),
            clock = clock,
        ),
    )

    @BeforeEach
    fun setUp() {
        clock.setNow(OCCURRED_AT_MILLIS.toDateTime())
        contextHolder.value = context(WRITE_MODE_RW)
        every { impersonationContextHolder.getIfInScope() } returns contextHolder
        every { writeModeHelper.runWithReadWriteMode(any<() -> Any>()) } answers {
            inWriteMode(WRITE_MODE_RW, firstArg())
        }
        every { writeModeHelper.runWithReadOnlyMode(any<() -> Any>()) } answers {
            inWriteMode(WRITE_MODE_RO, firstArg())
        }
    }

    @Test
    fun `an action outside the scoped set gets no interceptor at all`() {
        assertThat(factory.create(postAction(WriteGateProbeAction::unscopedWrite))).isNull()
    }

    @Test
    fun `a scoped action gets an interceptor`() {
        assertThat(factory.create(postAction(WriteGateProbeAction::write))).isNotNull()
    }

    @Test
    fun `two mutating endpoints on one action class are audited under different details`() {
        writeInterceptor(WriteGateProbeAction::write).intercept(probeChain(WriteGateProbeAction::write))
        writeInterceptor(WriteGateProbeAction::otherWrite).intercept(probeChain(WriteGateProbeAction::otherWrite))

        assertThat(recordedIntents().map { it.detail }).containsExactly(WRITE_DETAIL, OTHER_WRITE_DETAIL)
        assertThat(asyncEvents.map { it.detail }).containsExactly(WRITE_DETAIL, OTHER_WRITE_DETAIL)
    }

    @Test
    fun `a mutation runs only after its WRITE_INTENT is durable`() {
        val intentsVisibleToTheMutation = mutableListOf<ShopifyImpersonationEvent>()
        val chain = probeChain(WriteGateProbeAction::write) { intentsVisibleToTheMutation.addAll(recordedIntents()) }

        assertThat(writeInterceptor(WriteGateProbeAction::write).intercept(chain)).isEqualTo(PROBE_RESULT)

        assertThat(intentsVisibleToTheMutation.map { it.detail }).containsExactly(WRITE_DETAIL)
        assertThat(writeModesObservedByTheAction).containsExactly(WRITE_MODE_RW)
        with(asyncEvents.single()) {
            assertThat(eventType).isEqualTo(ShopifyImpersonationEventProto.EventType.WRITE_RESULT)
            assertThat(outcome).isEqualTo("SUCCEEDED")
            assertThat(jti).isEqualTo(JWT_ID)
            assertThat(detail).isEqualTo(WRITE_DETAIL)
        }
    }

    @Test
    fun `an unauditable WRITE_INTENT denies the request and the mutation never runs`() {
        firehoseClient.acknowledged = false
        val chain = probeChain(WriteGateProbeAction::write)

        assertThatThrownBy { writeInterceptor(WriteGateProbeAction::write).intercept(chain) }
            .isForbidden(UNAUDITABLE_INTENT_MESSAGE)

        assertThat(chain.proceedCount).isEqualTo(0)
        assertThat(asyncEvents).isEmpty()
    }

    @Test
    fun `a mutation that throws still records a FAILED result and rethrows`() {
        val chain = probeChain(WriteGateProbeAction::write) { throw IllegalStateException(PROBE_FAILURE_MESSAGE) }

        assertThatThrownBy { writeInterceptor(WriteGateProbeAction::write).intercept(chain) }
            .isIllegalStateException(PROBE_FAILURE_MESSAGE)

        assertThat(chain.proceedCount).isEqualTo(1)
        assertThat(recordedIntents().map { it.detail }).containsExactly(WRITE_DETAIL)
        with(asyncEvents.single()) {
            assertThat(eventType).isEqualTo(ShopifyImpersonationEventProto.EventType.WRITE_RESULT)
            assertThat(outcome).isEqualTo("FAILED")
        }
    }

    @Test
    fun `a read-only session blocks a mutating action before it runs and audits nothing`() {
        contextHolder.value = context(WRITE_MODE_RO)
        val chain = probeChain(WriteGateProbeAction::write)

        assertThatThrownBy { writeInterceptor(WriteGateProbeAction::write).intercept(chain) }
            .isIncorrectWriteModeException(READ_ONLY_MESSAGE)

        assertThat(chain.proceedCount).isEqualTo(0)
        assertThat(writeModesObservedByTheAction).isEmpty()
        assertThat(firehoseClient.deliveryStreamRecords).isEmpty()
        assertThat(asyncEvents).isEmpty()
    }

    @Test
    fun `an exempt write-verb action is clamped rather than blocked under a read-only session`() {
        contextHolder.value = context(WRITE_MODE_RO)
        val chain = probeChain(WriteGateProbeAction::exemptWrite)

        assertThat(writeInterceptor(WriteGateProbeAction::exemptWrite).intercept(chain)).isEqualTo(PROBE_RESULT)

        assertThat(writeModesObservedByTheAction).containsExactly(WRITE_MODE_RO)
        assertThat(firehoseClient.deliveryStreamRecords).isEmpty()
        assertThat(asyncEvents).isEmpty()
    }

    @Test
    fun `a read is clamped to the session's write mode and audits nothing`() {
        contextHolder.value = context(WRITE_MODE_RO)
        val readInterceptor = factory.create(WriteGateProbeAction::read.asAction(DispatchMechanism.GET))!!

        assertThat(readInterceptor.intercept(probeChain(WriteGateProbeAction::read))).isEqualTo(PROBE_RESULT)

        assertThat(writeModesObservedByTheAction).containsExactly(WRITE_MODE_RO)
        assertThat(firehoseClient.deliveryStreamRecords).isEmpty()
        assertThat(asyncEvents).isEmpty()
    }

    @Test
    fun `a request with no impersonation context is a complete no-op`() {
        contextHolder.value = null
        val chain = probeChain(WriteGateProbeAction::write)

        assertThatCode { writeInterceptor(WriteGateProbeAction::write).intercept(chain) }.doesNotThrowAnyException()

        assertThat(chain.proceedCount).isEqualTo(1)
        assertThat(writeModesObservedByTheAction).containsExactly(null)
        assertThat(firehoseClient.deliveryStreamRecords).isEmpty()
        assertThat(asyncEvents).isEmpty()
    }

    private fun inWriteMode(writeMode: WriteMode, block: () -> Any): Any {
        writeModeInScope = writeMode
        return try {
            block()
        } finally {
            writeModeInScope = null
        }
    }

    /** Records the clamp the body observed, exactly as a real action would read it off the write mode adjudicator. */
    private fun probeChain(function: KFunction<*>, onProceed: () -> Unit = {}): ProbeChain {
        return ProbeChain(function) {
            writeModesObservedByTheAction.add(writeModeInScope)
            onProceed()
            PROBE_RESULT
        }
    }

    private fun writeInterceptor(function: KFunction<*>): ApplicationInterceptor {
        return factory.create(postAction(function))!!
    }

    private fun postAction(function: KFunction<*>) = function.asAction(DispatchMechanism.POST)

    private fun recordedIntents(): List<ShopifyImpersonationEvent> {
        return ShopifyImpersonationAuditRecords.recordedOn(firehoseClient)
            .filter { it.eventType == ShopifyImpersonationEventProto.EventType.WRITE_INTENT }
    }

    private fun context(writeMode: WriteMode): ImpersonationContext {
        return ImpersonationContext.fromVerified(
            ImpersonationClaims.create(
                dest = brandToken.id,
                sub = actorToken.id,
                aud = AUDIENCE,
                sid = SESSION_ID,
                jti = JWT_ID,
                issuedAt = Date(OCCURRED_AT_MILLIS),
                writeMode = writeMode,
                posLinkId = posLinkId,
            ),
        )
    }
}

/**
 * Counts how many times the gate let the action body run, so a test can assert that a blocked or unauditable write
 * never reached it. [action] and [httpCall] are unreachable by design: the gate decides from the function alone.
 */
private class ProbeChain(
    override val function: KFunction<*>,
    private val onProceed: () -> Any,
) : Chain {
    var proceedCount: Int = 0
        private set

    override val args: List<Any?> = listOf()

    override val action: WebAction
        get() = error("the write gate must not read the action instance")

    override val httpCall: HttpCall
        get() = error("the write gate must not read the HttpCall")

    override fun proceed(args: List<Any?>): Any {
        proceedCount += 1
        return onProceed()
    }
}

private class WriteGateProbeAction {
    @Get("/impersonation-gate-probe-read")
    @ShopifySalesChannelAppScoping
    fun read(): String = PROBE_RESULT

    @Post("/impersonation-gate-probe-write")
    @ShopifySalesChannelAppScoping
    fun write(): String = PROBE_RESULT

    @Post("/impersonation-gate-probe-other-write")
    @ShopifySalesChannelAppScoping
    fun otherWrite(): String = PROBE_RESULT

    @Post("/impersonation-gate-probe-exempt-write")
    @ShopifySalesChannelAppScoping
    @NonMutatingForShopifyImpersonation
    fun exemptWrite(): String = PROBE_RESULT

    @Post("/impersonation-gate-probe-unscoped-write")
    fun unscopedWrite(): String = PROBE_RESULT
}
