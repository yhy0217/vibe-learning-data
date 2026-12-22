package com.faire.shop_integration.faire.brand.admin

import com.faire.api.isBadRequest
import com.faire.api.isConflict
import com.faire.api.isForbidden
import com.faire.api.isTooManyRequests
import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.TokenType.USER
import com.faire.common.toDateTime
import com.faire.core.env.BackendConfigKey.SHOPIFY_SALES_CHANNEL_PUBLIC_KEY
import com.faire.core.env.ConfigVars
import com.faire.core.env.Env
import com.faire.core.env.FakeConfigVars
import com.faire.core.env.RealEnv
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.core.session.SessionData
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.Clock
import com.faire.core.time.TestClock
import com.faire.retailers.internal_service.GetUserInformationByTokenResponse
import com.faire.retrofit.FakeCall
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.secret_config_vars.ShopIntegrationImpersonationSecretConfigKey
import com.faire.settings.FakeSettings
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting
import com.faire.settings.ShopIntegrationSetting.BLOCK_SHOPIFY_IMPERSONATION_DX_EVENTS_FOR_USER
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_IMPERSONATION
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_IMPERSONATION_DX_SURVEY
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.ShopifyImpersonateStore
import com.faire.shop_integration.ShopifyImpersonateTokenRequest.Action.ACTION_UNKNOWN
import com.faire.shop_integration.ShopifyImpersonateTokenRequest.Action.END
import com.faire.shop_integration.ShopifyImpersonateTokenRequest.Action.MINT
import com.faire.shop_integration.authentication.shopify.impersonation.ImpersonationClaims
import com.faire.shop_integration.authentication.shopify.impersonation.ImpersonationSigningKeys
import com.faire.shop_integration.authentication.shopify.impersonation.ShopifyImpersonationTokenVerifier
import com.faire.shop_integration.authentication.shopify.impersonation.audit.ShopifyImpersonationEvent
import com.faire.shop_integration.authentication.shopify.impersonation.audit.ShopifyImpersonationEventRecorder
import com.faire.shop_integration.faire.brand.admin.ShopifyImpersonationService.SessionEnded
import com.faire.users.FakeInternalUserInformationClientModule
import com.faire.users.FakeInternalUserInformationServiceApi
import com.faire.users.InternalUserInformationClient
import com.faire.vendor.amazon.KinesisFirehoseClient
import com.faire.vendor.amazon.KinesisRecord
import com.faire.vendor.dx.DxManager
import com.faire.vendor.dx.DxServiceApi
import com.faire.vendor.dx.FakeDxServiceApi
import com.faire.vendor.dx.TestDxApiModule
import com.faire.vendor.dx.TestDxCloudApiModule
import com.faire.vendor.dx.model.TrackEventRequest
import com.faire.vendor.dx.model.TrackEventResponse
import com.faire.writemode.WriteMode
import com.faire.writemode.WriteMode.WRITE_MODE_RO
import com.faire.writemode.WriteMode.WRITE_MODE_RW
import com.google.gson.Gson
import com.google.inject.Guice
import io.jsonwebtoken.Jwts
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.Date
import javax.crypto.SecretKey
import com.faire.shop_integration.proto.ShopifyImpersonationEvent as ShopifyImpersonationEventProto

private const val CURRENT_KEY = "current-impersonation-signing-key-32b"
private const val ISSUED_AT_MILLIS = 1_700_000_000_000L
private const val AUDIENCE = "shopify-app-client-id"
private const val PRIOR_SESSION_ID = "prior-session-id"
private const val PRIOR_JWT_ID = "prior-jwt-id"
private const val DEFAULT_STORE_URL = "impersonated-store.myshopify.com"
private const val OTHER_STORE_URL = "other-store.myshopify.com"
private const val EXPECTED_TTL_MILLIS = 60_000L
private const val ADMIN_EMAIL = "operator@faire.com"

@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class ShopifyImpersonationServiceTest {
    private val settings = FakeSettings.create(definitions = setOf(ShopIntegrationSetting))
    private val clock = TestClock()
    private val secretConfigVars = FakeSecretConfigVars()
    private val configVars = FakeConfigVars()
    private val capabilitiesClient = FakeCapabilitiesClient()
    private val sessionDataProvider = InMemorySessionDataProvider()
    private val rateLimiter = FakeRateLimiter()
    private val firehoseClient = RecordingFirehoseClient()
    private val surveyDeduplicator = InMemorySurveyDeduplicator()
    private val stores = mutableListOf<ShopifyImpersonateStore>()
    private val brandToken: Token<BRAND> = Token.generate()
    private val defaultPosLinkId: String = Token.generate<RETAILER_POS_LINK>().id

    private lateinit var signingKeys: ImpersonationSigningKeys
    private lateinit var verifier: ShopifyImpersonationTokenVerifier
    private lateinit var adminSession: SessionData
    private lateinit var service: ShopifyImpersonationService
    private lateinit var dxServiceApi: FakeDxServiceApi
    private lateinit var dxManager: DxManager
    private lateinit var userInformationServiceApi: FakeInternalUserInformationServiceApi
    private lateinit var internalUserInformationClient: InternalUserInformationClient

    @BeforeEach
    fun setUp() {
        stores.add(store(DEFAULT_STORE_URL, defaultPosLinkId))
        secretConfigVars.overrideSecret(
            ShopIntegrationImpersonationSecretConfigKey.SHOPIFY_IMPERSONATION_SIGNING_KEY,
            "[\"$CURRENT_KEY\"]",
        )
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION, true)
        configVars.overrideConfigValue(SHOPIFY_SALES_CHANNEL_PUBLIC_KEY, AUDIENCE)
        clock.setNow(ISSUED_AT_MILLIS.toDateTime())
        adminSession = sessionDataProvider.setAdminUser()
        grantCapabilities(CapabilityEnum.IMPERSONATE_SHOPIFY_APP_READ_ONLY)
        Logger.setInstances(
            env = null,
            clock = clock,
            gson = Gson(),
            externalLoggerFactories = setOf(TestErrorAppender.getFactory()),
            logMetadataEnhancer = null,
        )
        TestErrorAppender.reset()
        val injector = Guice.createInjector(
            object : KAbstractModule() {
                override fun configure() {
                    bind<SecretConfigVars>().toInstance(secretConfigVars)
                    bind<Gson>().toInstance(Gson())
                    bind<Settings>().toInstance(settings)
                    bind<Clock>().toInstance(clock)
                    bind<ConfigVars>().toInstance(configVars)
                    install(TestDxApiModule())
                    install(TestDxCloudApiModule())
                    install(FakeInternalUserInformationClientModule)
                }
            },
        )
        signingKeys = injector.getInstance(ImpersonationSigningKeys::class.java)
        verifier = injector.getInstance(ShopifyImpersonationTokenVerifier::class.java)
        dxServiceApi = injector.getInstance(FakeDxServiceApi::class.java)
        dxManager = injector.getInstance(DxManager::class.java)
        userInformationServiceApi = injector.getInstance(FakeInternalUserInformationServiceApi::class.java)
        internalUserInformationClient = injector.getInstance(InternalUserInformationClient::class.java)
        userInformationServiceApi.setUserInformationByToken(
            userToken = adminSession.userToken!!.id,
            userInformation = GetUserInformationByTokenResponse(emailAddress = ADMIN_EMAIL),
        )
        service = buildService(recorder(firehoseClient))
    }

    @Test
    fun `kill-switch off denies a start before anything is minted or audited`() {
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION, false)

        assertThatThrownBy { service.execute(startRequest()) }.isForbidden()

        assertThat(firehoseClient.records).isEmpty()
    }

    @Test
    fun `an unsupported action is rejected`() {
        assertThatThrownBy { service.execute(startRequest().copy(action = ACTION_UNKNOWN)) }
            .isBadRequest("action must be MINT or END")
    }

    @Test
    fun `an unsupported action is rejected after the kill-switch rather than before it`() {
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION, false)

        assertThatThrownBy { service.execute(startRequest().copy(action = ACTION_UNKNOWN)) }.isForbidden()
    }

    @Test
    fun `an unsupported action is rejected after the presented token is verified rather than before it`() {
        val presented = sign(priorClaims(WRITE_MODE_RO), Jwts.SIG.HS256.key().build())

        assertThatThrownBy { service.execute(renewRequest(presented).copy(action = ACTION_UNKNOWN)) }.isForbidden()
    }

    @Test
    fun `a start mints a read-only token that expires in exactly 60 seconds`() {
        val minted = service.mint(startRequest())

        with(minted) {
            assertThat(writeMode).isEqualTo(WRITE_MODE_RO)
            assertThat(expiresAtMillis).isEqualTo(ISSUED_AT_MILLIS + EXPECTED_TTL_MILLIS)
            assertThat(sid).isNotBlank()
        }
        val claims = verifier.validate(minted.token)
        with(claims) {
            assertThat(dest).isEqualTo(brandToken.id)
            assertThat(sub).isEqualTo(adminSession.userToken!!.id)
            assertThat(aud).isEqualTo(AUDIENCE)
            assertThat(sid).isEqualTo(minted.sid)
            assertThat(writeMode).isEqualTo(WRITE_MODE_RO)
            assertThat(exp.time - iat.time).isEqualTo(EXPECTED_TTL_MILLIS)
        }
    }

    @Test
    fun `a start emits a blocking START event carrying the actor, brand and store`() {
        val minted = service.mint(startRequest())

        val event = firehoseClient.impersonationRecords.single()
        with(event) {
            assertThat(eventType).isEqualTo(ShopifyImpersonationEventProto.EventType.START)
            assertThat(sid).isEqualTo(minted.sid)
            assertThat(writeMode).isEqualTo(WRITE_MODE_RO)
            assertThat(actorToken).isEqualTo(adminSession.userToken!!.id)
            assertThat(brandToken).isEqualTo(this@ShopifyImpersonationServiceTest.brandToken.id)
            assertThat(posLinkId).isEqualTo(defaultPosLinkId)
            assertThat(jti).isEqualTo(verifier.validate(minted.token).jti)
            assertThat(occurredAt).isEqualTo(clock.currentInstant())
        }
    }

    @Test
    fun `a start is denied when the operator holds neither impersonation capability`() {
        grantCapabilities(CapabilityEnum.DEFAULT_EMPLOYEE)

        assertThatThrownBy { service.execute(startRequest()) }
            .isForbidden("You are missing the following capabilities: IMPERSONATE_SHOPIFY_APP_READ_ONLY")

        assertThat(firehoseClient.records).isEmpty()
    }

    @Test
    fun `a start requesting read-write is granted read-only, needing only the read-only capability`() {
        val minted = service.mint(startRequest().copy(requestedWriteMode = WRITE_MODE_RW))

        assertThat(minted.writeMode).isEqualTo(WRITE_MODE_RO)
        assertThat(verifier.validate(minted.token).writeMode).isEqualTo(WRITE_MODE_RO)
    }

    @Test
    fun `a start refuses to mint when the audit stream declines the record`() {
        val unacknowledgingService = buildService(recorder(RecordingFirehoseClient(acknowledged = false)))

        assertThatThrownBy { unacknowledgingService.execute(startRequest()) }.isForbidden()
    }

    @Test
    fun `a start refuses to mint when the audit emit throws`() {
        val disabledStreamService = buildService(
            recorder(firehoseClient, disabledStreams = listOf(KinesisFirehoseClient.SHOPIFY_IMPERSONATION_EVENTS)),
        )

        assertThatThrownBy { disabledStreamService.execute(startRequest()) }.isForbidden()

        assertThat(firehoseClient.records).isEmpty()
    }

    @Test
    fun `a renewal keeps the session id, mints a fresh token id and emits nothing`() {
        val presented = sign(priorClaims(WRITE_MODE_RO))
        clock.setNow((ISSUED_AT_MILLIS + 55_000L).toDateTime())

        val minted = service.mint(renewRequest(presented))

        assertThat(minted.sid).isEqualTo(PRIOR_SESSION_ID)
        assertThat(minted.expiresAtMillis).isEqualTo(ISSUED_AT_MILLIS + 55_000L + EXPECTED_TTL_MILLIS)
        assertThat(verifier.validate(minted.token).jti).isNotEqualTo(PRIOR_JWT_ID)
        assertThat(firehoseClient.records).isEmpty()
    }

    @Test
    fun `a renewal accepts a token whose expiry has already lapsed`() {
        val presented = sign(priorClaims(WRITE_MODE_RO))
        clock.setNow((ISSUED_AT_MILLIS + 61_000L).toDateTime())

        val minted = service.mint(renewRequest(presented))

        assertThat(minted.sid).isEqualTo(PRIOR_SESSION_ID)
        assertThat(firehoseClient.records).isEmpty()
    }

    @Test
    fun `a renewal rejects a token signed with an unrelated key`() {
        val presented = sign(priorClaims(WRITE_MODE_RO), Jwts.SIG.HS256.key().build())

        assertThatThrownBy { service.execute(renewRequest(presented)) }.isForbidden()
    }

    @Test
    fun `a renewal rejects a token belonging to another operator`() {
        val presented = sign(priorClaims(WRITE_MODE_RO, sub = Token.generate<USER>().id))

        assertThatThrownBy { service.execute(renewRequest(presented)) }.isForbidden()

        assertThat(firehoseClient.records).isEmpty()
        assertThat(rateLimiter.sessionKeys).isEmpty()
    }

    /**
     * A same-mode renewal is the dangerous shape: it emits no START, so without this check the finder of another
     * operator's token would hold a live credential under that operator's session with no audit record at all.
     */
    @Test
    fun `a renewal of another operator's token is rejected before it can ride their session rate limit`() {
        rateLimiter.allowSessionStart = false
        val presented = sign(priorClaims(WRITE_MODE_RO, sub = Token.generate<USER>().id))

        assertThatThrownBy { service.execute(renewRequest(presented)) }.isForbidden()

        assertThat(rateLimiter.sessionKeys).isEmpty()
        assertThat(rateLimiter.sessionStartKeys).isEmpty()
    }

    @Test
    fun `an elevation of another operator's token is rejected even when the capability would allow it`() {
        grantCapabilities(
            CapabilityEnum.IMPERSONATE_SHOPIFY_APP_READ_ONLY,
            CapabilityEnum.IMPERSONATE_SHOPIFY_APP,
        )
        val presented = sign(priorClaims(WRITE_MODE_RO, sub = Token.generate<USER>().id))

        assertThatThrownBy {
            service.execute(renewRequest(presented).copy(requestedWriteMode = WRITE_MODE_RW))
        }.isForbidden()

        assertThat(firehoseClient.records).isEmpty()
    }

    @Test
    fun `a declined audit record is logged rather than denying the request silently`() {
        val unacknowledgingService = buildService(recorder(RecordingFirehoseClient(acknowledged = false)))

        assertThatThrownBy { unacknowledgingService.execute(startRequest()) }.isForbidden()

        assertThat(TestErrorAppender.takeMessages())
            .contains("Failed to record a Shopify impersonation START event")
    }

    @Test
    fun `a renewal rejects a token minted for another brand`() {
        val presented = sign(priorClaims(WRITE_MODE_RO).copy(dest = Token.generate<BRAND>().id))

        assertThatThrownBy { service.execute(renewRequest(presented)) }.isForbidden()

        assertThat(firehoseClient.records).isEmpty()
    }

    @Test
    fun `a read-only session cannot elevate itself without the read-write capability`() {
        val presented = sign(priorClaims(WRITE_MODE_RO))

        assertThatThrownBy {
            service.execute(renewRequest(presented).copy(requestedWriteMode = WRITE_MODE_RW))
        }.isForbidden("You are missing the following capabilities: IMPERSONATE_SHOPIFY_APP")

        assertThat(firehoseClient.records).isEmpty()
    }

    @Test
    fun `an elevation emits a new START under the same session id`() {
        grantCapabilities(
            CapabilityEnum.IMPERSONATE_SHOPIFY_APP_READ_ONLY,
            CapabilityEnum.IMPERSONATE_SHOPIFY_APP,
        )
        val presented = sign(priorClaims(WRITE_MODE_RO))

        val minted = service.mint(renewRequest(presented).copy(requestedWriteMode = WRITE_MODE_RW))

        assertThat(minted.writeMode).isEqualTo(WRITE_MODE_RW)
        assertThat(minted.sid).isEqualTo(PRIOR_SESSION_ID)
        with(firehoseClient.impersonationRecords.single()) {
            assertThat(eventType).isEqualTo(ShopifyImpersonationEventProto.EventType.START)
            assertThat(sid).isEqualTo(PRIOR_SESSION_ID)
            assertThat(writeMode).isEqualTo(WRITE_MODE_RW)
        }
    }

    @Test
    fun `a downgrade emits a new START under the same session id`() {
        grantCapabilities(
            CapabilityEnum.IMPERSONATE_SHOPIFY_APP_READ_ONLY,
            CapabilityEnum.IMPERSONATE_SHOPIFY_APP,
        )
        val presented = sign(priorClaims(WRITE_MODE_RW))

        val minted = service.mint(renewRequest(presented).copy(requestedWriteMode = WRITE_MODE_RO))

        assertThat(minted.writeMode).isEqualTo(WRITE_MODE_RO)
        assertThat(minted.sid).isEqualTo(PRIOR_SESSION_ID)
        with(firehoseClient.impersonationRecords.single()) {
            assertThat(sid).isEqualTo(PRIOR_SESSION_ID)
            assertThat(writeMode).isEqualTo(WRITE_MODE_RO)
        }
    }

    @Test
    fun `ending a session emits END with the presented session and token ids`() {
        val emitted = mutableListOf<ShopifyImpersonationEvent>()
        val recordingService = buildService(recorder(firehoseClient, emitAsync = { emitted.add(it) }))
        val presented = sign(priorClaims(WRITE_MODE_RO))

        assertThat(recordingService.execute(endRequest(presented))).isEqualTo(SessionEnded)

        with(emitted.single()) {
            assertThat(eventType).isEqualTo(ShopifyImpersonationEventProto.EventType.END)
            assertThat(sid).isEqualTo(PRIOR_SESSION_ID)
            assertThat(jti).isEqualTo(PRIOR_JWT_ID)
            assertThat(writeMode).isEqualTo(WRITE_MODE_RO)
        }
        assertThat(firehoseClient.records).isEmpty()
    }

    @Test
    fun `ending a session still succeeds when the audit emit fails`() {
        val failingService = buildService(
            recorder(firehoseClient, emitAsync = { throw IllegalStateException("Firehose unavailable") }),
        )
        val presented = sign(priorClaims(WRITE_MODE_RO))

        assertThat(failingService.execute(endRequest(presented))).isEqualTo(SessionEnded)
    }

    @Test
    fun `ending a session without a token is rejected`() {
        assertThatThrownBy { service.execute(endRequest(presentedToken = null)) }
            .isBadRequest("token is required to end an impersonation session")
    }

    @Test
    fun `ending a session succeeds and still emits END when the brand has no active Shopify store`() {
        val emitted = mutableListOf<ShopifyImpersonationEvent>()
        val recordingService = buildService(recorder(firehoseClient, emitAsync = { emitted.add(it) }))
        val presented = sign(priorClaims(WRITE_MODE_RO))
        stores.clear()

        assertThat(recordingService.execute(endRequest(presented))).isEqualTo(SessionEnded)

        with(emitted.single()) {
            assertThat(eventType).isEqualTo(ShopifyImpersonationEventProto.EventType.END)
            assertThat(sid).isEqualTo(PRIOR_SESSION_ID)
            assertThat(posLinkId).isEqualTo(defaultPosLinkId)
        }
    }

    @Test
    fun `ending a session emits END without a store when neither the token nor the brand names one`() {
        val emitted = mutableListOf<ShopifyImpersonationEvent>()
        val recordingService = buildService(recorder(firehoseClient, emitAsync = { emitted.add(it) }))
        val presented = sign(priorClaims(WRITE_MODE_RO, posLinkId = null))
        stores.clear()

        assertThat(recordingService.execute(endRequest(presented))).isEqualTo(SessionEnded)

        with(emitted.single()) {
            assertThat(eventType).isEqualTo(ShopifyImpersonationEventProto.EventType.END)
            assertThat(posLinkId).isNull()
        }
    }

    /**
     * The audit-enriching store read must not be able to fail the teardown it decorates.
     */
    @Test
    fun `ending a session emits END without a store when the store lookup fails`() {
        val emitted = mutableListOf<ShopifyImpersonationEvent>()
        val recordingService = buildService(
            eventRecorder = recorder(firehoseClient, emitAsync = { emitted.add(it) }),
            storesResolver = ShopifyImpersonateStoresResolver { throw IllegalStateException("replica unavailable") },
        )
        val presented = sign(priorClaims(WRITE_MODE_RO, posLinkId = null))

        assertThat(recordingService.execute(endRequest(presented))).isEqualTo(SessionEnded)

        with(emitted.single()) {
            assertThat(eventType).isEqualTo(ShopifyImpersonationEventProto.EventType.END)
            assertThat(sid).isEqualTo(PRIOR_SESSION_ID)
            assertThat(posLinkId).isNull()
        }
    }

    @Test
    fun `ending a read-write session succeeds and still emits END without the read-write capability`() {
        val emitted = mutableListOf<ShopifyImpersonationEvent>()
        val recordingService = buildService(recorder(firehoseClient, emitAsync = { emitted.add(it) }))
        val presented = sign(priorClaims(WRITE_MODE_RW))
        grantCapabilities(CapabilityEnum.DEFAULT_EMPLOYEE)

        assertThat(recordingService.execute(endRequest(presented))).isEqualTo(SessionEnded)

        with(emitted.single()) {
            assertThat(eventType).isEqualTo(ShopifyImpersonationEventProto.EventType.END)
            assertThat(sid).isEqualTo(PRIOR_SESSION_ID)
            assertThat(writeMode).isEqualTo(WRITE_MODE_RW)
        }
    }

    @Test
    fun `ending a session is not charged against the renewal ceiling`() {
        val emitted = mutableListOf<ShopifyImpersonationEvent>()
        val recordingService = buildService(recorder(firehoseClient, emitAsync = { emitted.add(it) }))
        rateLimiter.allowSession = false
        val presented = sign(priorClaims(WRITE_MODE_RO))

        assertThat(recordingService.execute(endRequest(presented))).isEqualTo(SessionEnded)

        assertThat(rateLimiter.sessionKeys).isEmpty()
        assertThat(emitted.single().eventType).isEqualTo(ShopifyImpersonationEventProto.EventType.END)
    }

    @Test
    fun `ending a session rejects a token minted for another brand and emits nothing`() {
        val emitted = mutableListOf<ShopifyImpersonationEvent>()
        val recordingService = buildService(recorder(firehoseClient, emitAsync = { emitted.add(it) }))
        val presented = sign(priorClaims(WRITE_MODE_RO).copy(dest = Token.generate<BRAND>().id))

        assertThatThrownBy { recordingService.execute(endRequest(presented)) }.isForbidden()

        assertThat(emitted).isEmpty()
        assertThat(firehoseClient.records).isEmpty()
    }

    @Test
    fun `ending a session is denied when the kill-switch is off`() {
        val emitted = mutableListOf<ShopifyImpersonationEvent>()
        val recordingService = buildService(recorder(firehoseClient, emitAsync = { emitted.add(it) }))
        val presented = sign(priorClaims(WRITE_MODE_RO))
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION, false)

        assertThatThrownBy { recordingService.execute(endRequest(presented)) }.isForbidden()

        assertThat(emitted).isEmpty()
    }

    @Test
    fun `ending a session sends one DX survey event describing the session and the operator`() {
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION_DX_SURVEY, true)
        val presented = sign(priorClaims(WRITE_MODE_RO))

        assertThat(service.execute(endRequest(presented))).isEqualTo(SessionEnded)

        with(dxServiceApi.trackedEvents.single()) {
            assertThat(name).isEqualTo("shopify_impersonation_session_ended")
            assertThat(email).isEqualTo(ADMIN_EMAIL)
            assertThat(githubUsername).isNull()
            assertThat(testData).isTrue()
            assertThat(metadata).containsExactly(
                entry("sid", PRIOR_SESSION_ID),
                entry("brand_token", brandToken.id),
                entry("pos_link_id", defaultPosLinkId),
                entry("write_mode", "read_only"),
                entry("admin_capability", "read_only"),
            )
        }
    }

    @Test
    fun `the DX survey event reports a read-write session run by a read-write operator`() {
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION_DX_SURVEY, true)
        grantCapabilities(
            CapabilityEnum.IMPERSONATE_SHOPIFY_APP_READ_ONLY,
            CapabilityEnum.IMPERSONATE_SHOPIFY_APP,
        )
        val presented = sign(priorClaims(WRITE_MODE_RW, posLinkId = null))
        stores.clear()

        service.execute(endRequest(presented))

        assertThat(dxServiceApi.trackedEvents.single().metadata).contains(
            entry("pos_link_id", ""),
            entry("write_mode", "read_write"),
            entry("admin_capability", "read_write"),
        )
    }

    @Test
    fun `ending a session sends no DX survey event while the survey setting is off`() {
        val presented = sign(priorClaims(WRITE_MODE_RO))

        assertThat(service.execute(endRequest(presented))).isEqualTo(SessionEnded)

        assertThat(dxServiceApi.trackedEvents).isEmpty()
        assertThat(surveyDeduplicator.claimedSids).isEmpty()
    }

    @Test
    fun `ending a session sends no DX survey event when the operator is blocked`() {
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION_DX_SURVEY, true)
        settings.writeSingleValue(BLOCK_SHOPIFY_IMPERSONATION_DX_EVENTS_FOR_USER, true)
        val presented = sign(priorClaims(WRITE_MODE_RO))

        assertThat(service.execute(endRequest(presented))).isEqualTo(SessionEnded)

        assertThat(dxServiceApi.trackedEvents).isEmpty()
        assertThat(surveyDeduplicator.claimedSids).isEmpty()
    }

    @Test
    fun `ending the same session twice sends exactly one DX survey event`() {
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION_DX_SURVEY, true)
        val emitted = mutableListOf<ShopifyImpersonationEvent>()
        val recordingService = buildService(recorder(firehoseClient, emitAsync = { emitted.add(it) }))
        val presented = sign(priorClaims(WRITE_MODE_RO))

        assertThat(recordingService.execute(endRequest(presented))).isEqualTo(SessionEnded)
        assertThat(recordingService.execute(endRequest(presented))).isEqualTo(SessionEnded)

        assertThat(dxServiceApi.trackedEvents).hasSize(1)
        assertThat(emitted.map { it.eventType }).containsExactly(
            ShopifyImpersonationEventProto.EventType.END,
            ShopifyImpersonationEventProto.EventType.END,
        )
    }

    @Test
    fun `ending a session sends no DX survey event when the operator has no email`() {
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION_DX_SURVEY, true)
        userInformationServiceApi.reset()
        val presented = sign(priorClaims(WRITE_MODE_RO))

        assertThat(service.execute(endRequest(presented))).isEqualTo(SessionEnded)

        assertThat(dxServiceApi.trackedEvents).isEmpty()
        assertThat(surveyDeduplicator.claimedSids).isEmpty()
    }

    @Test
    fun `ending a session still succeeds and emits END when the operator lookup fails`() {
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION_DX_SURVEY, true)
        userInformationServiceApi.shouldThrowError = true
        val emitted = mutableListOf<ShopifyImpersonationEvent>()
        val recordingService = buildService(recorder(firehoseClient, emitAsync = { emitted.add(it) }))
        val presented = sign(priorClaims(WRITE_MODE_RO))

        assertThat(recordingService.execute(endRequest(presented))).isEqualTo(SessionEnded)

        assertThat(emitted.single().eventType).isEqualTo(ShopifyImpersonationEventProto.EventType.END)
        assertThat(dxServiceApi.trackedEvents).isEmpty()
    }

    @Test
    fun `ending a session still succeeds and emits END when DX rejects the event`() {
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION_DX_SURVEY, true)
        val emitted = mutableListOf<ShopifyImpersonationEvent>()
        val dxDownService = buildService(
            eventRecorder = recorder(firehoseClient, emitAsync = { emitted.add(it) }),
            surveyDxManager = failingDxManager(),
        )
        val presented = sign(priorClaims(WRITE_MODE_RO))

        assertThat(dxDownService.execute(endRequest(presented))).isEqualTo(SessionEnded)

        assertThat(emitted.single().eventType).isEqualTo(ShopifyImpersonationEventProto.EventType.END)
    }

    @Test
    fun `a DX survey event DX rejected is sent by the next END for the same session`() {
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION_DX_SURVEY, true)
        val presented = sign(priorClaims(WRITE_MODE_RO))
        buildService(recorder(firehoseClient), surveyDxManager = failingDxManager()).execute(endRequest(presented))

        assertThat(surveyDeduplicator.claimedSids).isEmpty()

        service.execute(endRequest(presented))

        assertThat(dxServiceApi.trackedEvents).hasSize(1)
        assertThat(surveyDeduplicator.claimedSids).containsExactly(PRIOR_SESSION_ID)
    }

    @Test
    fun `starting a session sends one DX started event describing the session and the operator`() {
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION_DX_SURVEY, true)

        val minted = service.mint(startRequest())

        with(dxServiceApi.trackedEvents.single()) {
            assertThat(name).isEqualTo("shopify_impersonation_session_started")
            assertThat(email).isEqualTo(ADMIN_EMAIL)
            assertThat(testData).isTrue()
            assertThat(metadata).containsExactly(
                entry("sid", minted.sid),
                entry("brand_token", brandToken.id),
                entry("pos_link_id", defaultPosLinkId),
                entry("write_mode", "read_only"),
                entry("admin_capability", "read_only"),
            )
        }
        assertThat(surveyDeduplicator.claimedSids).isEmpty()
    }

    @Test
    fun `renewing a session sends no DX event`() {
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION_DX_SURVEY, true)

        service.mint(renewRequest(sign(priorClaims(WRITE_MODE_RO))))

        assertThat(dxServiceApi.trackedEvents).isEmpty()
    }

    @Test
    fun `changing a session's write mode sends no DX event`() {
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION_DX_SURVEY, true)
        grantCapabilities(
            CapabilityEnum.IMPERSONATE_SHOPIFY_APP_READ_ONLY,
            CapabilityEnum.IMPERSONATE_SHOPIFY_APP,
        )

        service.mint(renewRequest(sign(priorClaims(WRITE_MODE_RO))).copy(requestedWriteMode = WRITE_MODE_RW))

        assertThat(dxServiceApi.trackedEvents).isEmpty()
    }

    @Test
    fun `starting a session sends no DX event while the survey setting is off`() {
        service.mint(startRequest())

        assertThat(dxServiceApi.trackedEvents).isEmpty()
    }

    @Test
    fun `starting a session still mints a token when DX rejects the started event`() {
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION_DX_SURVEY, true)
        val dxDownService = buildService(recorder(firehoseClient), surveyDxManager = failingDxManager())

        val minted = dxDownService.mint(startRequest())

        assertThat(minted.token).isNotBlank()
    }

    @Test
    fun `a started session that is then ended sends one started and one ended DX event`() {
        settings.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION_DX_SURVEY, true)

        val minted = service.mint(startRequest())
        service.execute(endRequest(minted.token))

        assertThat(dxServiceApi.trackedEvents.map { it.name }).containsExactly(
            "shopify_impersonation_session_started",
            "shopify_impersonation_session_ended",
        )
        assertThat(dxServiceApi.trackedEvents.map { it.metadata?.get("sid") }).containsOnly(minted.sid)
    }

    @Test
    fun `a start pins the chosen store into the minted token`() {
        stores.add(store(OTHER_STORE_URL, Token.generate<RETAILER_POS_LINK>().id))

        val minted = service.mint(startRequest())

        assertThat(verifier.validate(minted.token).posLinkId).isEqualTo(defaultPosLinkId)
    }

    @Test
    fun `a multi-store renewal keeps the store pinned by the presented token without resending it`() {
        stores.add(store(OTHER_STORE_URL, Token.generate<RETAILER_POS_LINK>().id))
        val presented = sign(priorClaims(WRITE_MODE_RO))

        val minted = service.mint(renewRequest(presented).copy(requestedPosLinkId = null))

        assertThat(minted.sid).isEqualTo(PRIOR_SESSION_ID)
        assertThat(verifier.validate(minted.token).posLinkId).isEqualTo(defaultPosLinkId)
    }

    @Test
    fun `a renewal cannot move a pinned session to a different store`() {
        val otherPosLinkId = Token.generate<RETAILER_POS_LINK>().id
        stores.add(store(OTHER_STORE_URL, otherPosLinkId))
        val presented = sign(priorClaims(WRITE_MODE_RO))

        val minted = service.mint(renewRequest(presented).copy(requestedPosLinkId = otherPosLinkId))

        assertThat(verifier.validate(minted.token).posLinkId).isEqualTo(defaultPosLinkId)
    }

    @Test
    fun `a renewal presenting a token pinned to a store that is no longer active is rejected`() {
        val presented = sign(priorClaims(WRITE_MODE_RO, posLinkId = Token.generate<RETAILER_POS_LINK>().id))

        assertThatThrownBy { service.execute(renewRequest(presented)) }
            .isBadRequest("posLinkId is not an active Shopify store for this brand")

        assertThat(firehoseClient.records).isEmpty()
    }

    @Test
    fun `a renewal of a token minted before the store claim existed pins the brand's only store`() {
        val presented = sign(priorClaims(WRITE_MODE_RO, posLinkId = null))

        val minted = service.mint(renewRequest(presented).copy(requestedPosLinkId = null))

        assertThat(verifier.validate(minted.token).posLinkId).isEqualTo(defaultPosLinkId)
    }

    @Test
    fun `a pos link id belonging to another brand is rejected`() {
        assertThatThrownBy {
            service.execute(startRequest().copy(requestedPosLinkId = Token.generate<RETAILER_POS_LINK>().id))
        }.isBadRequest("posLinkId is not an active Shopify store for this brand")

        assertThat(firehoseClient.records).isEmpty()
    }

    @Test
    fun `a brand with no active Shopify store cannot be impersonated`() {
        stores.clear()

        assertThatThrownBy { service.execute(startRequest()) }
            .isConflict("Brand has no active Shopify store to impersonate")
    }

    @Test
    fun `a brand with several active stores requires an explicit pos link id`() {
        stores.add(store(OTHER_STORE_URL, Token.generate<RETAILER_POS_LINK>().id))

        assertThatThrownBy { service.execute(startRequest().copy(requestedPosLinkId = null)) }
            .isBadRequest("posLinkId is required when the brand has more than one active Shopify store")
    }

    @Test
    fun `a renewal beyond the per-session ceiling is rejected before authorization`() {
        // The capability is revoked so that a rate limiter running after the capability gate would fail this with 403
        // rather than 429 — the ordering is what is being pinned, not merely the rejection.
        grantCapabilities(CapabilityEnum.DEFAULT_EMPLOYEE)
        rateLimiter.allowSession = false
        val presented = sign(priorClaims(WRITE_MODE_RO))

        assertThatThrownBy { service.execute(renewRequest(presented)) }.isTooManyRequests()

        assertThat(rateLimiter.sessionKeys).containsExactly(PRIOR_SESSION_ID)
    }

    @Test
    fun `a start beyond the per-actor ceiling is rejected`() {
        rateLimiter.allowSessionStart = false

        assertThatThrownBy { service.execute(startRequest()) }.isTooManyRequests()

        assertThat(rateLimiter.sessionStartKeys).containsExactly(adminSession.userToken!!)
    }

    private fun buildService(
        eventRecorder: ShopifyImpersonationEventRecorder,
        storesResolver: ShopifyImpersonateStoresResolver = ShopifyImpersonateStoresResolver { stores.toList() },
        surveyDxManager: DxManager = dxManager,
    ): ShopifyImpersonationService {
        val accessChecker = ShopifyImpersonationAccessChecker(
            settings = settings,
            capabilitiesClient = capabilitiesClient,
            sessionDataProvider = sessionDataProvider,
        )
        return ShopifyImpersonationService(
            accessChecker = accessChecker,
            tokenVerifier = verifier,
            storesResolver = storesResolver,
            tokenMinter = ShopifyImpersonateTokenMinter(
                signingKeys = signingKeys,
                configVars = configVars,
                clock = clock,
            ),
            rateLimiter = rateLimiter,
            eventRecorder = eventRecorder,
            surveyTrigger = ShopifyImpersonationSurveyTrigger(
                settings = settings,
                accessChecker = accessChecker,
                internalUserInformationClient = internalUserInformationClient,
                deduplicator = surveyDeduplicator,
                dxManager = surveyDxManager,
                env = RealEnv.create(Env.TEST),
            ),
            clock = clock,
        )
    }

    private fun failingDxManager(): DxManager {
        return Guice.createInjector(
            object : KAbstractModule() {
                override fun configure() {
                    bind<Clock>().toInstance(clock)
                    bind<DxServiceApi>().toInstance(
                        object : DxServiceApi {
                            override fun trackEvent(request: TrackEventRequest) =
                                FakeCall.mockError<TrackEventResponse>(code = 503) { "{}" }
                        },
                    )
                    install(TestDxCloudApiModule())
                }
            },
        ).getInstance(DxManager::class.java)
    }

    private fun recorder(
        client: KinesisFirehoseClient,
        disabledStreams: Collection<String> = listOf(),
        emitAsync: (ShopifyImpersonationEvent) -> Unit = {},
    ): ShopifyImpersonationEventRecorder {
        return ShopifyImpersonationEventRecorder(
            kinesisFirehoseClient = client,
            env = RealEnv.create(Env.TEST),
            disabledStreams = { disabledStreams },
            emitAndAwaitAck = { event ->
                check(client.putRecords(KinesisFirehoseClient.SHOPIFY_IMPERSONATION_EVENTS, listOf(event)))
            },
            emitAsync = emitAsync,
        )
    }

    private fun startRequest(): ShopifyImpersonationService.SessionRequest {
        return ShopifyImpersonationService.SessionRequest(
            action = MINT,
            brandToken = brandToken,
            presentedToken = null,
            requestedWriteMode = null,
            requestedPosLinkId = defaultPosLinkId,
        )
    }

    private fun renewRequest(presentedToken: String): ShopifyImpersonationService.SessionRequest {
        return startRequest().copy(presentedToken = presentedToken)
    }

    private fun endRequest(presentedToken: String?): ShopifyImpersonationService.SessionRequest {
        return ShopifyImpersonationService.SessionRequest(
            action = END,
            brandToken = brandToken,
            presentedToken = presentedToken,
            requestedWriteMode = null,
            requestedPosLinkId = null,
        )
    }

    private fun priorClaims(
        writeMode: WriteMode,
        posLinkId: String? = defaultPosLinkId,
        sub: String = adminSession.userToken!!.id,
    ): ImpersonationClaims {
        return ImpersonationClaims.create(
            dest = brandToken.id,
            sub = sub,
            aud = AUDIENCE,
            sid = PRIOR_SESSION_ID,
            jti = PRIOR_JWT_ID,
            issuedAt = Date(ISSUED_AT_MILLIS),
            writeMode = writeMode,
            posLinkId = posLinkId,
        )
    }

    private fun sign(claims: ImpersonationClaims, key: SecretKey = signingKeys.current): String {
        return Jwts.builder()
            .claims()
            .add(claims.toPayload())
            .and()
            .signWith(key, signingKeys.algorithm)
            .compact()
    }

    private fun store(storeUrl: String, posLinkId: String): ShopifyImpersonateStore {
        return ShopifyImpersonateStore(
            storeUrl = storeUrl,
            posLinkId = posLinkId,
            state = PosLinkState.LINKED,
        )
    }

    private fun grantCapabilities(vararg capabilities: CapabilityEnum) {
        capabilitiesClient.setUserCapabilities(
            userToken = adminSession.userToken!!,
            newCapabilities = capabilities.toSet(),
        )
    }
}

private fun ShopifyImpersonationService.mint(
    request: ShopifyImpersonationService.SessionRequest,
): ShopifyImpersonationService.MintedSession {
    return execute(request) as ShopifyImpersonationService.MintedSession
}

private class InMemorySessionDataProvider : TestSessionDataProvider() {
    private var currentSession: SessionData? = null

    override fun get(): SessionData? = currentSession

    override fun remove() {
        currentSession = null
    }

    override fun set(sessionData: SessionData): SessionData {
        currentSession = sessionData
        return sessionData
    }
}

private class FakeRateLimiter : ShopifyImpersonateTokenRateLimiter {
    var allowSession = true
    var allowSessionStart = true
    val sessionKeys = mutableListOf<String>()
    val sessionStartKeys = mutableListOf<Token<USER>>()

    override fun tryAcquireForSession(sid: String): Boolean {
        sessionKeys.add(sid)
        return allowSession
    }

    override fun tryAcquireForSessionStart(actorToken: Token<USER>): Boolean {
        sessionStartKeys.add(actorToken)
        return allowSessionStart
    }
}

private class RecordingFirehoseClient(
    private val acknowledged: Boolean = true,
) : KinesisFirehoseClient {
    val records = mutableListOf<KinesisRecord>()

    val impersonationRecords: List<ShopifyImpersonationEvent>
        get() = records.filterIsInstance<ShopifyImpersonationEvent>()

    override fun putRecords(deliveryStream: String, records: List<KinesisRecord>): Boolean {
        this.records.addAll(records)
        return acknowledged
    }
}

private class InMemorySurveyDeduplicator : ShopifyImpersonationSurveyDeduplicator {
    val claimedSids = mutableSetOf<String>()

    override fun tryClaim(sid: String): Boolean = claimedSids.add(sid)

    override fun release(sid: String) {
        claimedSids.remove(sid)
    }
}
