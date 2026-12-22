package com.faire.shipping.fulfillment.endpoint

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.BasicUser
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.FulfillmentTestHelper
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentSyncSetting
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.shipping.proto.UpdateFulfillmentSyncSettingsRequest
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncSettingsAdminActionTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var fulfillmentSyncSettingsAdminAction: FulfillmentSyncSettingsAdminAction

    @Inject
    private lateinit var fulfillmentSyncSettingsService: FulfillmentSyncSettingsService

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    fun `getSyncSettings returns all sync settings for a brand and vendor`() {
        sessionDataProvider.set(BasicUser(isEmployee = true))
        val brandToken = Token.generate<BRAND>()

        seedDefaultSyncSettings(brandToken)

        val response = actionScopedRequestInformationProvider.enteringActionScope {
            fulfillmentSyncSettingsAdminAction.getSyncSettings(brandToken = brandToken)
        }

        assertThat(response.settings).hasSize(FulfillmentSyncSettingsService.CONFIGURABLE_TYPES.size)

        val settingsMap = response.settings.associate { it.configType to it.enabled }
        FulfillmentTestHelper.assertDefaultConfigTypeEnablement(settingsMap)

        assertSettingsIdentity(response.settings, brandToken)
    }

    @Test
    fun `getSyncSettings returns empty list when no settings exist for brand`() {
        sessionDataProvider.set(BasicUser(isEmployee = true))
        val brandToken = Token.generate<BRAND>()
        val response = actionScopedRequestInformationProvider.enteringActionScope {
            fulfillmentSyncSettingsAdminAction.getSyncSettings(brandToken = brandToken)
        }
        assertThat(response.settings).isEmpty()
    }

    @Test
    fun `getSyncSettings persists missing config types as disabled with tokens`() {
        sessionDataProvider.set(BasicUser(isEmployee = true))
        val brandToken = Token.generate<BRAND>()
        seedProductSyncEnabled(brandToken)

        val response = actionScopedRequestInformationProvider.enteringActionScope {
            fulfillmentSyncSettingsAdminAction.getSyncSettings(brandToken = brandToken)
        }

        assertThat(response.settings).hasSize(FulfillmentSyncSettingsService.CONFIGURABLE_TYPES.size)
        val settingsMap = response.settings.associate { it.configType to it.enabled }
        FulfillmentTestHelper.assertDefaultConfigTypeEnablement(settingsMap)
        assertSettingsIdentity(response.settings, brandToken)
    }

    @Test
    fun `updateSyncSettings updates multiple settings and returns all settings`() {
        sessionDataProvider.set(BasicUser(isEmployee = true))
        val brandToken = Token.generate<BRAND>()
        seedDefaultSyncSettings(brandToken)

        val response = actionScopedRequestInformationProvider.enteringActionScope {
            fulfillmentSyncSettingsAdminAction.updateSyncSettings(
                UpdateFulfillmentSyncSettingsRequest(
                    settings = listOf(
                        FulfillmentSyncSetting(
                            brandToken = brandToken.id,
                            configType = FulfillmentConfigType.INVENTORY_SYNC,
                            enabled = true,
                        ),
                        FulfillmentSyncSetting(
                            brandToken = brandToken.id,
                            configType = FulfillmentConfigType.PRODUCT_SYNC,
                            enabled = false,
                        ),
                    ),
                ),
            )
        }

        assertThat(response.settings).hasSize(FulfillmentSyncSettingsService.CONFIGURABLE_TYPES.size)

        val settingsMap = response.settings.associate { it.configType to it.enabled }
        assertThat(settingsMap[FulfillmentConfigType.INVENTORY_SYNC]).isTrue()
        assertThat(settingsMap[FulfillmentConfigType.PRODUCT_SYNC]).isFalse()
        assertThat(settingsMap[FulfillmentConfigType.ORDER_SYNC]).isFalse()
        assertThat(settingsMap[FulfillmentConfigType.SHIPMENT_TRACKING_SYNC]).isFalse()
        assertThat(settingsMap[FulfillmentConfigType.MEASUREMENTS_SYNC]).isFalse()

        assertSettingsIdentity(response.settings, brandToken)
    }

    @Test
    fun `updateSyncSettings returns a newly enabled missing type as enabled with a token`() {
        sessionDataProvider.set(BasicUser(isEmployee = true))
        val brandToken = Token.generate<BRAND>()
        seedProductSyncEnabled(brandToken)

        val response = actionScopedRequestInformationProvider.enteringActionScope {
            fulfillmentSyncSettingsAdminAction.updateSyncSettings(
                UpdateFulfillmentSyncSettingsRequest(
                    settings = listOf(
                        FulfillmentSyncSetting(
                            brandToken = brandToken.id,
                            configType = FulfillmentConfigType.MEASUREMENTS_SYNC,
                            enabled = true,
                        ),
                    ),
                ),
            )
        }

        assertThat(response.settings).hasSize(FulfillmentSyncSettingsService.CONFIGURABLE_TYPES.size)
        with(response.settings.single { it.configType == FulfillmentConfigType.MEASUREMENTS_SYNC }) {
            assertThat(enabled).isTrue()
            assertThat(token).isNotNull()
        }
        with(response.settings.single { it.configType == FulfillmentConfigType.PRODUCT_SYNC }) {
            assertThat(enabled).isTrue()
            assertThat(token).isNotNull()
        }
    }

    // Pure test-state seeding via the session-based overload, which writes within the provided transaction.
    private fun seedDefaultSyncSettings(brandToken: Token<BRAND>) {
        transactor.callPrimary { session ->
            fulfillmentSyncSettingsService.createDefaultsForOnboardingInSession(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        }
    }

    private fun seedProductSyncEnabled(brandToken: Token<BRAND>) {
        transactor.callPrimary { session ->
            fulfillmentSyncSettingsService.createOrUpdate(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.PRODUCT_SYNC,
                enabled = true,
            )
        }
    }

    private fun assertSettingsIdentity(settings: List<FulfillmentSyncSetting>, expectedBrandToken: Token<BRAND>) {
        for (setting in settings) {
            with(setting) {
                assertThat(brandToken).isEqualTo(expectedBrandToken.id)
                assertThat(fulfillmentVendor).isEqualTo(FulfillmentVendor.SHIPBOB)
                assertThat(token).isNotNull()
            }
        }
    }
}
