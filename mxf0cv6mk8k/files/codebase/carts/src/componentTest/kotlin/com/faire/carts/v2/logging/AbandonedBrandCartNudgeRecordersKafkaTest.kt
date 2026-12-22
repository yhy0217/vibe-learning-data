package com.faire.carts.v2.logging

import com.faire.carts.proto.AcknowledgeBrandCartNudgedRequest.NudgeType
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.core.firehose.FirehoseRecorderModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.kafka.FakeKafkaEventProducer
import com.faire.kafka.KafkaEventSettings
import com.faire.kafka.TestKafkaFirehoseModule
import com.faire.localization.NoopStringTranslatorModule
import com.faire.persistence.FakeMysqlModule
import com.faire.proto.carts.AbandonedBrandCartNudgeCandidateLog
import com.faire.proto.carts.AbandonedBrandCartNudgePromoLog
import com.faire.proto.carts.AbandonedBrandCartNudgeRequestLog
import com.faire.settings.SettingsMutator
import com.faire.settings.TestSettingsMementoModule
import com.faire.settings.definitions.registry.bindSettingsCollections
import com.faire.test.DefaultFaireTestModule
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.TestAmazonKinesisModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant

private const val PROTO_REQUESTS_TOPIC = "proto_abandoned_brand_cart_nudge_requests"
private const val PROTO_CANDIDATES_TOPIC = "proto_abandoned_brand_cart_nudge_candidates"
private const val NUDGE_REQUEST_ID = "nudge_request_id"
private val REQUESTED_AT: Instant = Instant.parse("2026-11-19T15:00:00Z")
private val CART_TOUCHED_AT: Instant = Instant.parse("2026-11-19T10:00:00Z")
private val ITEM_ADDED_AT: Instant = Instant.parse("2026-11-19T09:00:00Z")
private val NUDGE_ACKNOWLEDGED_AT: Instant = Instant.parse("2026-11-18T12:00:00Z")
private val PROMO_STARTED_AT: Instant = Instant.parse("2026-11-01T00:00:00Z")
private val PROMO_ENDS_AT: Instant = Instant.parse("2026-11-30T00:00:00Z")

@TagProductArea(ProductArea.CART)
@MiskTest(startService = true)
internal class AbandonedBrandCartNudgeRecordersKafkaTest {
    @MiskTestModule
    val module = AbandonedBrandCartNudgeRecordersKafkaTestModule()

    @Inject
    private lateinit var requestRecorder: AbandonedBrandCartNudgeRequestRecorder

    @Inject
    private lateinit var candidateRecorder: AbandonedBrandCartNudgeCandidateRecorder

    @Inject
    private lateinit var kafkaEventProducer: FakeKafkaEventProducer

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val retailerToken = Token.generate<RETAILER>()
    private val cartToken = Token.generate<CART>()
    private val brandToken = Token.generate<BRAND>()
    private val brandCartToken = Token.generate<BRAND_CART>()

    @BeforeEach
    fun setUp() {
        kafkaEventProducer.reset()
        kinesisFirehoseClient.reset()
        settingsMutator.writeSingleValue(KafkaEventSettings.KAFKA_FIREHOSE_STREAMS, listOf("*"))
    }

    @Test
    fun `request row is written to kafka`() {
        val request = requestRecord(NudgeType.BRAND, brandCartToken.id)

        requestRecorder.addRecord(request)
        requestRecorder.flush()

        assertThat(sentProtos<AbandonedBrandCartNudgeRequestLog>(PROTO_REQUESTS_TOPIC)).containsExactly(
            AbandonedBrandCartNudgeRequestLog(
                nudge_request_id = request.nudgeRequestId,
                retailer_token = request.retailerToken,
                cart_token = request.cartToken,
                requested_at = request.requestedAt.toEpochMilli(),
                candidate_count = request.candidateCount,
                nudge_returned = request.nudgeReturned,
                selected_type = "BRAND",
                selected_brand_cart_token = request.selectedBrandCartToken,
            ),
        )
    }

    @Test
    fun `faire source request row has no selected brand cart`() {
        requestRecorder.addRecord(requestRecord(NudgeType.FAIRE_SOURCE, null))
        requestRecorder.flush()

        val requestLog = sentProtos<AbandonedBrandCartNudgeRequestLog>(PROTO_REQUESTS_TOPIC).single()
        with(requestLog) {
            assertThat(selected_type).isEqualTo("FAIRE_SOURCE")
            assertThat(selected_brand_cart_token).isNull()
        }
    }

    @Test
    fun `candidate row is written to kafka`() {
        val promo = AbandonedBrandCartNudgePromo(
            program = "promo_program",
            startedAt = PROMO_STARTED_AT,
            endsAt = PROMO_ENDS_AT,
            maxDiscountBps = 1500,
        )
        val candidate = AbandonedBrandCartNudgeCandidateRecord(
            nudgeRequestId = NUDGE_REQUEST_ID,
            requestedAt = REQUESTED_AT,
            brandCartToken = brandCartToken.id,
            brandToken = brandToken.id,
            fulfilledByFaireBenefitsType = "fulfilled_by_faire_benefits_type",
            lastUpdatedByRetailerAt = CART_TOUCHED_AT,
            lastItemAddedAt = ITEM_ADDED_AT,
            nudgeAcknowledgedAt = NUDGE_ACKNOWLEDGED_AT,
            promos = listOf(promo),
            pickedBy = listOf("picked_by_selection"),
        )

        candidateRecorder.addRecord(candidate)
        candidateRecorder.flush()

        assertThat(sentProtos<AbandonedBrandCartNudgeCandidateLog>(PROTO_CANDIDATES_TOPIC)).containsExactly(
            AbandonedBrandCartNudgeCandidateLog(
                nudge_request_id = candidate.nudgeRequestId,
                requested_at = REQUESTED_AT.toEpochMilli(),
                brand_cart_token = candidate.brandCartToken,
                brand_token = candidate.brandToken,
                fulfilled_by_faire_benefits_type = candidate.fulfilledByFaireBenefitsType,
                last_updated_by_retailer_at = CART_TOUCHED_AT.toEpochMilli(),
                last_item_added_at = ITEM_ADDED_AT.toEpochMilli(),
                nudge_acknowledged_at = NUDGE_ACKNOWLEDGED_AT.toEpochMilli(),
                promos = listOf(
                    AbandonedBrandCartNudgePromoLog(
                        program = promo.program,
                        started_at = PROMO_STARTED_AT.toEpochMilli(),
                        ends_at = PROMO_ENDS_AT.toEpochMilli(),
                        max_discount_bps = promo.maxDiscountBps,
                    ),
                ),
                picked_by = candidate.pickedBy,
            ),
        )
    }

    @Test
    fun `candidate row writes missing values as null`() {
        val promo = AbandonedBrandCartNudgePromo(
            program = "promo_program",
            startedAt = null,
            endsAt = null,
            maxDiscountBps = null,
        )
        val candidate = AbandonedBrandCartNudgeCandidateRecord(
            nudgeRequestId = NUDGE_REQUEST_ID,
            requestedAt = REQUESTED_AT,
            brandCartToken = brandCartToken.id,
            brandToken = brandToken.id,
            fulfilledByFaireBenefitsType = null,
            lastUpdatedByRetailerAt = null,
            lastItemAddedAt = null,
            nudgeAcknowledgedAt = null,
            promos = listOf(promo),
            pickedBy = listOf(),
        )

        candidateRecorder.addRecord(candidate)
        candidateRecorder.flush()

        assertThat(sentProtos<AbandonedBrandCartNudgeCandidateLog>(PROTO_CANDIDATES_TOPIC)).containsExactly(
            AbandonedBrandCartNudgeCandidateLog(
                nudge_request_id = candidate.nudgeRequestId,
                requested_at = REQUESTED_AT.toEpochMilli(),
                brand_cart_token = candidate.brandCartToken,
                brand_token = candidate.brandToken,
                fulfilled_by_faire_benefits_type = null,
                last_updated_by_retailer_at = null,
                last_item_added_at = null,
                nudge_acknowledged_at = null,
                promos = listOf(
                    AbandonedBrandCartNudgePromoLog(
                        program = promo.program,
                        started_at = null,
                        ends_at = null,
                        max_discount_bps = null,
                    ),
                ),
                picked_by = listOf(),
            ),
        )
    }

    private fun requestRecord(
        selectedType: NudgeType,
        selectedBrandCartToken: String?,
    ): AbandonedBrandCartNudgeRequestRecord = AbandonedBrandCartNudgeRequestRecord(
        nudgeRequestId = NUDGE_REQUEST_ID,
        retailerToken = retailerToken.id,
        cartToken = cartToken.id,
        requestedAt = REQUESTED_AT,
        candidateCount = 2,
        nudgeReturned = true,
        selectedType = selectedType,
        selectedBrandCartToken = selectedBrandCartToken,
    )

    private inline fun <reified T> sentProtos(topic: String): List<T> {
        return kafkaEventProducer.sentProto
            .filter { it.topic() == topic }
            .map { it.value() as T }
    }
}

internal class AbandonedBrandCartNudgeRecordersKafkaTestModule : KAbstractModule() {
    override fun configure() {
        install(DefaultFaireTestModule())
        install(FakeMysqlModule)
        install(NoopStringTranslatorModule)
        install(TestAmazonKinesisModule)
        install(TestKafkaFirehoseModule)
        install(TestSettingsMementoModule)
        binder().bindSettingsCollections(KafkaEventSettings)
        install(
            FirehoseRecorderModule<AbandonedBrandCartNudgeRequestRecord, AbandonedBrandCartNudgeRequestRecorder>(),
        )
        install(
            FirehoseRecorderModule<AbandonedBrandCartNudgeCandidateRecord, AbandonedBrandCartNudgeCandidateRecorder>(),
        )
    }
}
