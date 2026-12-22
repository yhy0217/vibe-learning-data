package com.faire.misk.authentication

import com.faire.api.ApiException
import com.faire.app.AppHeaders.APP_IDENTIFIER
import com.faire.app.AppHeaders.APP_OS
import com.faire.app.AppHeaders.APP_OS_ANDROID
import com.faire.app.AppHeaders.APP_OS_IOS
import com.faire.app.AppIdentifiers
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.session.GlobalTestSessionDataProvider
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.UserSession
import com.faire.core.session.mfa.FakeMfaChallengeClient
import com.faire.core.session.mfa.MfaAction
import com.faire.core.session.mfa.MfaEnforcementSettings.MFA_EXEMPT_ACTIONS_FOR_RETAILER_MOBILE_APPS
import com.faire.core.session.mfa.MfaEnforcementSettings.REQUIRES_MFA_ENFORCEMENT_MODE
import com.faire.core.session.mfa.MfaRequiredException
import com.faire.core.session.mfa.RequiresMfa
import com.faire.core.session.mfa.metrics.RequiresMfaDecisionMetric
import com.faire.core.session.mfa.metrics.RequiresMfaDecisionMetric.Outcome
import com.faire.localization.NoopStringTranslatorModule
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.common.ApiErrorJsonSerializer
import com.faire.misk.web.exception.MfaRequiredExceptionMapper
import com.faire.misk.web.exception.MiskApiExceptionMapper
import com.faire.proto.session.MfaEnforcementModeEnum.MfaEnforcementMode
import com.faire.settings.SettingsMutator
import com.faire.webserver.ExtraHttpHeaders.MISSING_MFA_HEADER
import com.faire.webserver.exception.ServiceExceptionConverter
import com.google.inject.Module
import com.google.inject.util.Modules
import com.squareup.wire.GrpcStatus
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.FakeHttpCall
import misk.web.Get
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.exceptions.ExceptionMapperModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val MFA_PATH = "/requires-mfa"
private const val LINK_PAYMENT_CARD_PATH = "/link-payment-card"
private const val UNPROTECTED_PATH = "/unprotected"
private const val MFA_URL = "/prefix$MFA_PATH"
private const val LINK_PAYMENT_CARD_URL = "/prefix$LINK_PAYMENT_CARD_PATH"

@MiskTest(startService = true)
@TagProductArea(ProductArea.AUTH)
internal class RequiresMfaInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var mfaChallengeClient: FakeMfaChallengeClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var serviceExceptionConverter: ServiceExceptionConverter

    @Inject
    private lateinit var apiErrorJsonSerializer: ApiErrorJsonSerializer

    @AfterEach
    fun restoreSettings() {
        settingsMutator.writeSingleValue(REQUIRES_MFA_ENFORCEMENT_MODE, MfaEnforcementMode.ENFORCE)
        settingsMutator.writeSingleValue(MFA_EXEMPT_ACTIONS_FOR_RETAILER_MOBILE_APPS, setOf())
    }

    @Test
    fun `allows the request when the session answered a challenge for the endpoint's action`() {
        val session = sessionDataProvider.setRetailerUser()
        mfaChallengeClient.markAnswered(session.userSessionToken, MfaAction.TEST)

        val response = endpointInvoker.invoke(MFA_URL)

        assertThat(response.code).isEqualTo(200)
        assertThat(response.header(MISSING_MFA_HEADER)).isNull()
    }

    @Test
    fun `rejects with 403 and the MFA required header when the session has not answered a challenge`() {
        sessionDataProvider.setRetailerUser()

        val response = endpointInvoker.invoke(MFA_URL)

        assertThat(response.code).isEqualTo(403)
        assertThat(response.header(MISSING_MFA_HEADER)).isEqualTo(MfaAction.TEST.name)
        assertThat(response.body.string()).contains("MfaRequiredException")
        assertThatMetric(RequiresMfaDecisionMetric)
            .withLabels(
                RequiresMfaDecisionMetric.Labels.API withValue MFA_URL,
                RequiresMfaDecisionMetric.Labels.ACTION withValue MfaAction.TEST,
                RequiresMfaDecisionMetric.Labels.MODE withValue MfaEnforcementMode.ENFORCE,
                RequiresMfaDecisionMetric.Labels.OUTCOME withValue Outcome.NOT_ANSWERED,
            )
            .recordedAtLeastOneMetric()
    }

    @Test
    fun `gRPC responses for MFA required also carry the MFA required header`() {
        val httpCall = FakeHttpCall()
        val mapper = MfaRequiredExceptionMapper(
            serviceExceptionConverter = serviceExceptionConverter,
            apiErrorJsonSerializer = apiErrorJsonSerializer,
            currentHttpCall = ActionScoped.of(httpCall),
        )

        val response = mapper.toGrpcResponse(MfaRequiredException(MfaAction.TEST))

        assertThat(response.status).isEqualTo(GrpcStatus.PERMISSION_DENIED)
        assertThat(httpCall.responseHeaders[MISSING_MFA_HEADER]).isEqualTo(MfaAction.TEST.name)
    }

    @Test
    fun `rejects when only a different session answered a challenge`() {
        val otherSession = sessionDataProvider.setRetailerUser()
        mfaChallengeClient.markAnswered(otherSession.userSessionToken, MfaAction.TEST)
        sessionDataProvider.setRetailerUser()

        assertThat(endpointInvoker.invoke(MFA_URL).code).isEqualTo(403)
    }

    @Test
    fun `rejects an impersonating employee without asking for MFA`() {
        val session = sessionDataProvider.setRetailerUser(isEmployeeImpersonating = true)
        mfaChallengeClient.markAnswered(session.userSessionToken, MfaAction.TEST)

        val response = endpointInvoker.invoke(MFA_URL)

        assertThat(response.code).isEqualTo(403)
        assertThat(response.header(MISSING_MFA_HEADER)).isNull()
        assertThat(mfaChallengeClient.checks).isEqualTo(0)
    }

    @Test
    fun `shadow mode allows an impersonating employee`() {
        settingsMutator.writeSingleValue(REQUIRES_MFA_ENFORCEMENT_MODE, MfaEnforcementMode.SHADOW)
        sessionDataProvider.setRetailerUser(isEmployeeImpersonating = true)

        assertThat(endpointInvoker.invoke(MFA_URL).code).isEqualTo(200)
        assertThatMetric(RequiresMfaDecisionMetric)
            .withLabels(
                RequiresMfaDecisionMetric.Labels.API withValue MFA_URL,
                RequiresMfaDecisionMetric.Labels.ACTION withValue MfaAction.TEST,
                RequiresMfaDecisionMetric.Labels.MODE withValue MfaEnforcementMode.SHADOW,
                RequiresMfaDecisionMetric.Labels.OUTCOME withValue Outcome.IMPERSONATING,
            )
            .recordedAtLeastOneMetric()
    }

    @Test
    fun `rejects with 503 when sessions cannot answer the check`() {
        sessionDataProvider.setRetailerUser()
        mfaChallengeClient.unavailable = true

        val response = endpointInvoker.invoke(MFA_URL)

        assertThat(response.code).isEqualTo(503)
        assertThat(response.header(MISSING_MFA_HEADER)).isNull()
    }

    @Test
    fun `shadow mode allows an unanswered request and records that it would have been rejected`() {
        settingsMutator.writeSingleValue(REQUIRES_MFA_ENFORCEMENT_MODE, MfaEnforcementMode.SHADOW)
        sessionDataProvider.setRetailerUser()

        assertThat(endpointInvoker.invoke(MFA_URL).code).isEqualTo(200)
        assertThatMetric(RequiresMfaDecisionMetric)
            .withLabels(
                RequiresMfaDecisionMetric.Labels.API withValue MFA_URL,
                RequiresMfaDecisionMetric.Labels.ACTION withValue MfaAction.TEST,
                RequiresMfaDecisionMetric.Labels.MODE withValue MfaEnforcementMode.SHADOW,
                RequiresMfaDecisionMetric.Labels.OUTCOME withValue Outcome.NOT_ANSWERED,
            )
            .recordedAtLeastOneMetric()
    }

    @Test
    fun `shadow mode allows the request when sessions cannot answer the check`() {
        settingsMutator.writeSingleValue(REQUIRES_MFA_ENFORCEMENT_MODE, MfaEnforcementMode.SHADOW)
        sessionDataProvider.setRetailerUser()
        mfaChallengeClient.unavailable = true

        assertThat(endpointInvoker.invoke(MFA_URL).code).isEqualTo(200)
    }

    @Test
    fun `off mode allows the request without calling sessions`() {
        settingsMutator.writeSingleValue(REQUIRES_MFA_ENFORCEMENT_MODE, MfaEnforcementMode.OFF)
        sessionDataProvider.setRetailerUser()

        assertThat(endpointInvoker.invoke(MFA_URL).code).isEqualTo(200)
        assertThat(mfaChallengeClient.checks).isEqualTo(0)
    }

    @Test
    fun `unknown mode behaves like off mode`() {
        settingsMutator.writeSingleValue(REQUIRES_MFA_ENFORCEMENT_MODE, MfaEnforcementMode.MFA_ENFORCEMENT_MODE_UNKNOWN)
        sessionDataProvider.setRetailerUser()

        assertThat(endpointInvoker.invoke(MFA_URL).code).isEqualTo(200)
        assertThat(mfaChallengeClient.checks).isEqualTo(0)
    }

    @ParameterizedTest
    @ValueSource(strings = [APP_OS_ANDROID, APP_OS_IOS])
    fun `lets the retailer mobile app through without asking sessions for an exempt action`(appOs: String) {
        exemptLinkPaymentCard()
        sessionDataProvider.setRetailerUser()

        val response = invokeLinkPaymentCard(appOs, AppIdentifiers.RETAILER_APP_IDENTIFIER)

        assertThat(response.code).isEqualTo(200)
        assertThat(mfaChallengeClient.checks).isEqualTo(0)
        assertThatMetric(RequiresMfaDecisionMetric)
            .withLabels(
                RequiresMfaDecisionMetric.Labels.API withValue LINK_PAYMENT_CARD_URL,
                RequiresMfaDecisionMetric.Labels.ACTION withValue MfaAction.LINK_PAYMENT_CARD,
                RequiresMfaDecisionMetric.Labels.MODE withValue MfaEnforcementMode.ENFORCE,
                RequiresMfaDecisionMetric.Labels.OUTCOME withValue Outcome.EXEMPTED_RETAILER_MOBILE_APP,
            )
            .recordedAtLeastOneMetric()
    }

    @Test
    fun `rejects the retailer mobile app when the action is not exempt`() {
        sessionDataProvider.setRetailerUser()

        val response = invokeLinkPaymentCard(APP_OS_ANDROID, AppIdentifiers.RETAILER_APP_IDENTIFIER)

        assertThat(response.code).isEqualTo(403)
        assertThat(response.header(MISSING_MFA_HEADER)).isEqualTo(MfaAction.LINK_PAYMENT_CARD.name)
    }

    @Test
    fun `rejects the retailer mobile app for an action that is not in the exempt set`() {
        exemptLinkPaymentCard()
        sessionDataProvider.setRetailerUser()

        val response = endpointInvoker.invoke(
            MFA_URL,
            headers = appHeaders(APP_OS_ANDROID, AppIdentifiers.RETAILER_APP_IDENTIFIER),
        )

        assertThat(response.code).isEqualTo(403)
        assertThat(response.header(MISSING_MFA_HEADER)).isEqualTo(MfaAction.TEST.name)
    }

    @ParameterizedTest
    @ValueSource(strings = [AppIdentifiers.BRAND_APP_IDENTIFIER, AppIdentifiers.RETAILER_REPO_NAME])
    fun `rejects requests that are not from the retailer mobile app for an exempt action`(appIdentifier: String) {
        exemptLinkPaymentCard()
        sessionDataProvider.setRetailerUser()

        val response = invokeLinkPaymentCard(APP_OS_ANDROID, appIdentifier)

        assertThat(response.code).isEqualTo(403)
        assertThat(response.header(MISSING_MFA_HEADER)).isEqualTo(MfaAction.LINK_PAYMENT_CARD.name)
    }

    @Test
    fun `rejects a request without app headers for an exempt action`() {
        exemptLinkPaymentCard()
        sessionDataProvider.setRetailerUser()

        val response = endpointInvoker.invoke(LINK_PAYMENT_CARD_URL)

        assertThat(response.code).isEqualTo(403)
        assertThat(response.header(MISSING_MFA_HEADER)).isEqualTo(MfaAction.LINK_PAYMENT_CARD.name)
    }

    @Test
    fun `rejects an impersonating employee on the retailer mobile app for an exempt action`() {
        exemptLinkPaymentCard()
        sessionDataProvider.setRetailerUser(isEmployeeImpersonating = true)

        val response = invokeLinkPaymentCard(APP_OS_ANDROID, AppIdentifiers.RETAILER_APP_IDENTIFIER)

        assertThat(response.code).isEqualTo(403)
        assertThat(response.header(MISSING_MFA_HEADER)).isNull()
    }

    @Test
    fun `shadow mode records the exemption for the retailer mobile app`() {
        settingsMutator.writeSingleValue(REQUIRES_MFA_ENFORCEMENT_MODE, MfaEnforcementMode.SHADOW)
        exemptLinkPaymentCard()
        sessionDataProvider.setRetailerUser()

        assertThat(invokeLinkPaymentCard(APP_OS_ANDROID, AppIdentifiers.RETAILER_APP_IDENTIFIER).code).isEqualTo(200)
        assertThatMetric(RequiresMfaDecisionMetric)
            .withLabels(
                RequiresMfaDecisionMetric.Labels.API withValue LINK_PAYMENT_CARD_URL,
                RequiresMfaDecisionMetric.Labels.ACTION withValue MfaAction.LINK_PAYMENT_CARD,
                RequiresMfaDecisionMetric.Labels.MODE withValue MfaEnforcementMode.SHADOW,
                RequiresMfaDecisionMetric.Labels.OUTCOME withValue Outcome.EXEMPTED_RETAILER_MOBILE_APP,
            )
            .recordedAtLeastOneMetric()
    }

    @Test
    fun `endpoints without the annotation are not checked`() {
        sessionDataProvider.setRetailerUser()

        assertThat(endpointInvoker.invoke("/prefix$UNPROTECTED_PATH").code).isEqualTo(200)
        assertThat(mfaChallengeClient.checks).isEqualTo(0)
    }

    private fun exemptLinkPaymentCard() {
        settingsMutator.writeSingleValue(
            MFA_EXEMPT_ACTIONS_FOR_RETAILER_MOBILE_APPS,
            setOf(MfaAction.LINK_PAYMENT_CARD.name),
        )
    }

    private fun invokeLinkPaymentCard(appOs: String, appIdentifier: String) =
        endpointInvoker.invoke(LINK_PAYMENT_CARD_URL, headers = appHeaders(appOs, appIdentifier))

    private fun appHeaders(appOs: String, appIdentifier: String) =
        httpHeadersOf(APP_OS to appOs, APP_IDENTIFIER to appIdentifier)

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(
                object : Module by Modules.override(TestMiskCoreModule())
                    .with(
                        object : KAbstractModule() {
                            override fun configure() {
                                bind<SessionDataProvider>().to<GlobalTestSessionDataProvider>()
                                bind<TestSessionDataProvider>().to<GlobalTestSessionDataProvider>()
                            }
                        },
                    ) {},
            )

            install(NoopStringTranslatorModule)
            install(WebActionModule.createWithPrefix<TestAction>("/prefix/"))
            install(ExceptionMapperModule.create<ApiException, MiskApiExceptionMapper>())
            install(ExceptionMapperModule.create<MfaRequiredException, MfaRequiredExceptionMapper>())
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            @Get(MFA_PATH)
            @UserSession(allowAnyRole = true)
            @RequiresMfa(MfaAction.TEST)
            fun requiresMfa(): String = "protected"

            @Get(LINK_PAYMENT_CARD_PATH)
            @UserSession(allowAnyRole = true)
            @RequiresMfa(MfaAction.LINK_PAYMENT_CARD)
            fun linkPaymentCard(): String = "protected"

            @Get(UNPROTECTED_PATH)
            @UserSession(allowAnyRole = true)
            fun unprotected(): String = "unprotected"
        }
    }
}
