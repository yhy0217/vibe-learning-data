package com.faire.shop_integration.faire.brand.admin

import com.faire.api.isForbidden
import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.TestCapabilitiesModule
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.GlobalTestSessionDataProvider
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.kafka.BackendTestKafkaFirehoseModule
import com.faire.kafka.FakeKafkaEventProducer
import com.faire.kafka.KafkaEventSettings.KAFKA_FIREHOSE_STREAMS
import com.faire.retailers.internal_service.GetUserInformationByTokenResponse
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_IMPERSONATION
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_IMPERSONATION_DX_SURVEY
import com.faire.shop_integration.ShopifyImpersonateTokenRequest
import com.faire.shop_integration.ShopifyImpersonateTokenRequest.Action.END
import com.faire.shop_integration.ShopifyImpersonateTokenRequest.Action.MINT
import com.faire.shop_integration.authentication.shopify.impersonation.ShopifyImpersonationTokenVerifier
import com.faire.shop_integration.authentication.shopify.impersonation.audit.ShopifyImpersonationEvent
import com.faire.shop_integration.faire.brand.admin.ShopifyImpersonationService.MintedSession
import com.faire.shop_integration.faire.brand.admin.ShopifyImpersonationService.SessionEnded
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.faire.users.FakeInternalUserInformationServiceApi
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.dx.FakeDxServiceApi
import com.faire.writemode.WriteMode.WRITE_MODE_RO
import com.google.inject.Module
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture
import com.faire.shop_integration.proto.ShopifyImpersonationEvent as ShopifyImpersonationEventProto

private const val PROTO_STREAM_NAME = "proto_shopify_impersonation_events"
private const val START_AUDIT_FAILURE_MESSAGE = "Failed to record a Shopify impersonation START event"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class ShopifyImpersonationServiceRealDependencyTest {
    @MiskTestModule
    val module: Module = object : Module by Modules.override(TestBrandsShopifyModule()).with(
        object : KAbstractModule() {
            override fun configure() {
                install(TestCapabilitiesModule)
                install(BackendTestKafkaFirehoseModule)
                bind<SessionDataProvider>().to<GlobalTestSessionDataProvider>()
                bind<TestSessionDataProvider>().to<GlobalTestSessionDataProvider>()
            }
        },
    ) {}

    @Inject
    private lateinit var shopifyImpersonationService: ShopifyImpersonationService

    @Inject
    private lateinit var shopifyImpersonationTokenVerifier: ShopifyImpersonationTokenVerifier

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var kafkaEventProducer: FakeKafkaEventProducer

    @Inject
    private lateinit var capabilitiesClient: FakeCapabilitiesClient

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var dxServiceApi: FakeDxServiceApi

    @Inject
    private lateinit var internalUserInformationServiceApi: FakeInternalUserInformationServiceApi

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var adminSession: SessionData
    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION, true)
        settingsMutator.writeSingleValue(KAFKA_FIREHOSE_STREAMS, listOf(PROTO_STREAM_NAME))
        adminSession = sessionDataProvider.setAdminUser()
        capabilitiesClient.setUserCapabilities(
            userToken = adminSession.userToken!!,
            newCapabilities = setOf(CapabilityEnum.IMPERSONATE_SHOPIFY_APP_READ_ONLY),
        )
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .completeIntegrationOnboarding()
            .buildBrandTester()
    }

    @Test
    fun `mints a verifiable token pinned to the brand's only active store and emits a START event`() {
        val minted = shopifyImpersonationService.execute(
            ShopifyImpersonationService.SessionRequest(
                action = MINT,
                brandToken = brandsPosTester.brandToken,
                presentedToken = null,
                requestedWriteMode = null,
                requestedPosLinkId = null,
            ),
        ) as MintedSession

        assertThat(minted.writeMode).isEqualTo(WRITE_MODE_RO)
        val claims = shopifyImpersonationTokenVerifier.validate(minted.token)
        with(claims) {
            assertThat(dest).isEqualTo(brandsPosTester.brandToken.id)
            assertThat(sub).isEqualTo(adminSession.userToken!!.id)
            assertThat(sid).isEqualTo(minted.sid)
            assertThat(writeMode).isEqualTo(WRITE_MODE_RO)
            assertThat(posLinkId).isEqualTo(brandsPosTester.posLinkToken!!.id)
            assertThat(exp.time).isEqualTo(minted.expiresAtMillis)
        }
        assertThat(kafkaEventProducer.sentProto.map { it.topic() }).containsExactly(PROTO_STREAM_NAME)
        with(impersonationEvents().single()) {
            assertThat(eventType).isEqualTo(ShopifyImpersonationEventProto.EventType.START)
            assertThat(sid).isEqualTo(minted.sid)
            assertThat(jti).isEqualTo(claims.jti)
            assertThat(actorToken).isEqualTo(adminSession.userToken!!.id)
            assertThat(brandToken).isEqualTo(brandsPosTester.brandToken.id)
            assertThat(posLinkId).isEqualTo(brandsPosTester.posLinkToken!!.id)
        }
    }

    @Test
    fun `denies a mint when the impersonation stream is not enabled in KAFKA_FIREHOSE_STREAMS`() {
        settingsMutator.writeSingleValue(KAFKA_FIREHOSE_STREAMS, listOf())

        assertThatThrownBy { shopifyImpersonationService.execute(sessionRequest(action = MINT, presentedToken = null)) }
            .isForbidden("Shopify impersonation START cannot be audited")
        assertThat(TestErrorAppender.takeMessages()).containsExactly(START_AUDIT_FAILURE_MESSAGE)
        assertThat(kafkaEventProducer.sentProto).isEmpty()
    }

    @Test
    fun `denies a mint when Kafka does not acknowledge the START event`() {
        val originalSend = kafkaEventProducer.sendOp
        try {
            kafkaEventProducer.sendOp = { _, _, callback ->
                val failure = IllegalStateException("Kafka unavailable")
                callback.onCompletion(null, failure)
                CompletableFuture.failedFuture(failure)
            }

            assertThatThrownBy {
                shopifyImpersonationService.execute(sessionRequest(action = MINT, presentedToken = null))
            }
                .isForbidden("Shopify impersonation START cannot be audited")
            assertThat(TestErrorAppender.takeMessages()).containsExactly(START_AUDIT_FAILURE_MESSAGE)
            assertThat(kafkaEventProducer.sentProto.map { it.topic() }).containsExactly(PROTO_STREAM_NAME)
        } finally {
            kafkaEventProducer.sendOp = originalSend
        }
    }

    @Test
    fun `a session started then ended twice sends one started and one ended DX survey event`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION_DX_SURVEY, true)
        dxServiceApi.trackedEvents.clear()
        internalUserInformationServiceApi.setUserInformationByToken(
            userToken = adminSession.userToken!!.id,
            userInformation = GetUserInformationByTokenResponse(emailAddress = "operator@faire.com"),
        )
        val minted = shopifyImpersonationService.execute(sessionRequest(action = MINT, presentedToken = null))
            as MintedSession

        repeat(2) {
            assertThat(shopifyImpersonationService.execute(sessionRequest(action = END, presentedToken = minted.token)))
                .isEqualTo(SessionEnded)
        }

        assertThat(dxServiceApi.trackedEvents.map { it.name }).containsExactly(
            "shopify_impersonation_session_started",
            "shopify_impersonation_session_ended",
        )
        dxServiceApi.trackedEvents.forEach {
            assertThat(it.email).isEqualTo("operator@faire.com")
            assertThat(it.metadata).containsEntry("sid", minted.sid)
        }
    }

    private fun sessionRequest(
        action: ShopifyImpersonateTokenRequest.Action,
        presentedToken: String?,
    ): ShopifyImpersonationService.SessionRequest {
        return ShopifyImpersonationService.SessionRequest(
            action = action,
            brandToken = brandsPosTester.brandToken,
            presentedToken = presentedToken,
            requestedWriteMode = null,
            requestedPosLinkId = null,
        )
    }

    private fun impersonationEvents(): List<ShopifyImpersonationEvent> {
        return kinesisFirehoseClient.deliveryStreamRecords.values
            .flatten()
            .filterIsInstance<ShopifyImpersonationEvent>()
    }
}
