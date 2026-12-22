package com.faire.carts.v2.logging

import com.faire.carts.BrandCartFixture
import com.faire.carts.CoreCartSetting
import com.faire.carts.CoreCartSetting.ENABLE_ABANDONED_BRAND_CART_NUDGE_LOGGING_261116
import com.faire.carts.v2.AbandonedBrandCartNudgeSelection.MOST_RECENTLY_TOUCHED_PROMO_24H_HEAD_START
import com.faire.carts.v2.BrandCandidate
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.context.SyntheticTrafficContext
import com.faire.core.firehose.FirehoseRecorderModule
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.ActionScopedHttpServletRequestModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.FakeSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.kafka.FakeKafkaEventProducer
import com.faire.kafka.KafkaEventSettings
import com.faire.kafka.TestKafkaFirehoseModule
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.FakeMysqlModule
import com.faire.proto.carts.AbandonedBrandCartNudgeCandidateLog
import com.faire.proto.carts.AbandonedBrandCartNudgeRequestLog
import com.faire.proto.data.UserRole
import com.faire.settings.SettingsMutator
import com.faire.settings.TestSettingsMementoModule
import com.faire.settings.definitions.registry.bindSettingsCollections
import com.faire.test.DefaultFaireTestModule
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.TestAmazonKinesisModule
import com.google.common.util.concurrent.MoreExecutors
import com.google.inject.Key
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.scope.ActionScope
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.Optional
import java.util.concurrent.ExecutorService

private const val REQUESTS_TOPIC = "proto_abandoned_brand_cart_nudge_requests"
private const val CANDIDATES_TOPIC = "proto_abandoned_brand_cart_nudge_candidates"
private const val REQUESTED_AT_MILLIS = 1_700_000_400_000L

@TagProductArea(ProductArea.CART)
@MiskTest(startService = true)
internal class AbandonedBrandCartNudgeRequestLoggerTest {
    @MiskTestModule
    val module = AbandonedBrandCartNudgeRequestLoggerTestModule()

    @Inject
    private lateinit var nudgeRequestLogger: AbandonedBrandCartNudgeRequestLogger

    @Inject
    private lateinit var requestRecorder: AbandonedBrandCartNudgeRequestRecorder

    @Inject
    private lateinit var candidateRecorder: AbandonedBrandCartNudgeCandidateRecorder

    @Inject
    private lateinit var actionScope: ActionScope

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var kafkaEventProducer: FakeKafkaEventProducer

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    private val retailerToken = Token.generate<RETAILER>()
    private val cartToken = Token.generate<CART>()
    private val brandCart = BrandCartFixture.create()
    private val sessionData = FakeRetailerSessionData(retailerToken = retailerToken)

    @BeforeEach
    fun setUp() {
        kafkaEventProducer.reset()
        kinesisFirehoseClient.reset()
        settingsMutator.writeSingleValue(KafkaEventSettings.KAFKA_FIREHOSE_STREAMS, listOf("*"))
    }

    @Test
    fun `records the request and its candidates under the returned id`() {
        val nudgeRequestId = record(sessionData, requestInformation = null)

        assertThat(nudgeRequestId).isNotNull()
        val requestLog = sentProtos<AbandonedBrandCartNudgeRequestLog>(REQUESTS_TOPIC).single()
        with(requestLog) {
            assertThat(nudge_request_id).isEqualTo(nudgeRequestId)
            assertThat(requested_at).isEqualTo(REQUESTED_AT_MILLIS)
        }
        assertThat(
            sentProtos<AbandonedBrandCartNudgeCandidateLog>(CANDIDATES_TOPIC).map { it.nudge_request_id to it.brand_cart_token },
        ).containsExactly(nudgeRequestId to brandCart.token)
    }

    @Test
    fun `records nothing when the setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_ABANDONED_BRAND_CART_NUDGE_LOGGING_261116, false)

        assertRecordsNothing(sessionData, requestInformation = null)
    }

    @Test
    fun `records nothing for an impersonated session`() {
        assertRecordsNothing(ImpersonatedRetailerSessionData(retailerToken), requestInformation = null)
    }

    @Test
    fun `records nothing for a perf dark read`() {
        val requestInformation = mockk<RequestInformation>(relaxed = true) {
            every { isPerfDarkReads } returns true
            every { getHeader(any()) } returns null
        }

        assertRecordsNothing(sessionData, requestInformation)
    }

    @Test
    fun `records nothing for synthetic traffic`() {
        val requestInformation = mockk<RequestInformation>(relaxed = true) {
            every { isPerfDarkReads } returns false
            every { getHeader(any()) } returns null
            every { getHeader(SyntheticTrafficContext.SYNTHETIC_TRAFFIC_HEADER) } returns "true"
        }

        assertRecordsNothing(sessionData, requestInformation)
    }

    private fun assertRecordsNothing(sessionData: SessionData, requestInformation: RequestInformation?) {
        val nudgeRequestId = record(sessionData, requestInformation)

        assertThat(nudgeRequestId).isNull()
        assertThat(kafkaEventProducer.sentProto).isEmpty()
    }

    private fun record(sessionData: SessionData, requestInformation: RequestInformation?): String? {
        val seedData = mapOf<Key<*>, Any?>(
            Key.get(typeLiteral<Optional<RequestInformation>>()) to Optional.ofNullable(requestInformation),
        )
        val nudgeRequestId = actionScope.create(seedData).inScope {
            nudgeRequestLogger.record(sessionData, input())
        }
        requestRecorder.flush()
        candidateRecorder.flush()
        return nudgeRequestId
    }

    private fun input(): AbandonedBrandCartNudgeLogInput {
        val candidate = BrandCandidate(brandCart = brandCart, priority = brandCart.lastUpdatedByRetailerAt!!)
        return AbandonedBrandCartNudgeLogInput(
            retailerToken = retailerToken,
            cartToken = cartToken,
            brandCarts = listOf(brandCart),
            brandPromoCollections = mapOf(),
            picks = mapOf(MOST_RECENTLY_TOUCHED_PROMO_24H_HEAD_START to candidate),
            shownCandidate = candidate,
            nudgeReturned = true,
            requestedAt = Instant.ofEpochMilli(REQUESTED_AT_MILLIS),
        )
    }

    private inline fun <reified T> sentProtos(topic: String): List<T> {
        return kafkaEventProducer.sentProto
            .filter { it.topic() == topic }
            .map { it.value() as T }
    }
}

private class ImpersonatedRetailerSessionData(
    override val retailerToken: Token<RETAILER>,
) : FakeSessionData(
    retailerToken = retailerToken,
    type = SessionData.SessionType.USER,
    userRoles = setOf(UserRole.RETAILER),
),
    RetailerSessionData {
    override val impersonatorToken: Token<USER> = Token.generate()
}

internal class AbandonedBrandCartNudgeRequestLoggerTestModule : KAbstractModule() {
    override fun configure() {
        install(DefaultFaireTestModule())
        install(FakeMysqlModule)
        install(NoopStringTranslatorModule)
        install(TestAmazonKinesisModule)
        install(TestKafkaFirehoseModule)
        install(TestSettingsMementoModule)
        install(ActionScopedHttpServletRequestModule)
        install(ActionScopedRequestInformationModule)
        binder().bindSettingsCollections(KafkaEventSettings, CoreCartSetting)
        install(
            FirehoseRecorderModule<AbandonedBrandCartNudgeRequestRecord, AbandonedBrandCartNudgeRequestRecorder>(),
        )
        install(
            FirehoseRecorderModule<AbandonedBrandCartNudgeCandidateRecord, AbandonedBrandCartNudgeCandidateRecorder>(),
        )
        bind<ExecutorService>().annotatedWith<ForAbandonedBrandCartNudgeLogging>()
            .toInstance(MoreExecutors.newDirectExecutorService())
    }
}
