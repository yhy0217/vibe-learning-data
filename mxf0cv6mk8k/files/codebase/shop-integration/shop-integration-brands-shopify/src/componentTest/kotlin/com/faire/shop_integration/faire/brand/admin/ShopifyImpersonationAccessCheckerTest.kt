package com.faire.shop_integration.faire.brand.admin

import com.faire.api.isForbidden
import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.TestCapabilitiesModule
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.GlobalTestSessionDataProvider
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.settings.FakeSettings
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_IMPERSONATION
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class ShopifyImpersonationAccessCheckerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(TestCapabilitiesModule)
            install(FakeSettings.createModule())
            bind<SessionDataProvider>().to<GlobalTestSessionDataProvider>()
            bind<TestSessionDataProvider>().to<GlobalTestSessionDataProvider>()
        }
    }

    @Inject
    private lateinit var checker: ShopifyImpersonationAccessChecker

    @Inject
    private lateinit var capabilitiesClient: FakeCapabilitiesClient

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var adminSession: SessionData

    @BeforeEach
    fun setup() {
        adminSession = sessionDataProvider.setAdminUser()
        grantCapabilities(CapabilityEnum.IMPERSONATE_SHOPIFY_APP_READ_ONLY)
    }

    @Test
    fun `does not throw when operator holds the write capability`() {
        grantCapabilities(CapabilityEnum.IMPERSONATE_SHOPIFY_APP)

        assertThatCode { checker.requireAccess() }.doesNotThrowAnyException()
    }

    @Test
    fun `does not throw when operator holds the read-only capability`() {
        grantCapabilities(CapabilityEnum.IMPERSONATE_SHOPIFY_APP_READ_ONLY)

        assertThatCode { checker.requireAccess() }.doesNotThrowAnyException()
    }

    @Test
    fun `rejects an admin operator who holds neither impersonation capability`() {
        grantCapabilities(CapabilityEnum.DEFAULT_EMPLOYEE)

        assertThatThrownBy { checker.requireAccess() }
            .isForbidden("You are missing the following capabilities: IMPERSONATE_SHOPIFY_APP_READ_ONLY")
    }

    @Test
    fun `rejects any operator when the impersonation kill-switch is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_IMPERSONATION, false)

        assertThatThrownBy { checker.requireAccess() }.isForbidden()
    }

    private fun grantCapabilities(vararg capabilities: CapabilityEnum) {
        capabilitiesClient.setUserCapabilities(
            userToken = adminSession.userToken!!,
            newCapabilities = capabilities.toSet(),
        )
    }
}
