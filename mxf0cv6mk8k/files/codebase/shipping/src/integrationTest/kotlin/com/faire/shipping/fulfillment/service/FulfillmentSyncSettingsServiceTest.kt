package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.FulfillmentTestHelper
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentSyncSettings
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentSyncSettingsQueries
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val BRAND_TOKEN = "b_abc123".toToken<BRAND>()

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncSettingsServiceTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    lateinit var fulfillmentSyncSettingsService: FulfillmentSyncSettingsService

    @Inject
    lateinit var dbFulfillmentSyncSettingsFactory: DbFulfillmentSyncSettings.Factory

    @Inject
    @CrdbDefaultCustom
    lateinit var transactor: Transactor

    @Test
    fun `createOrUpdate creates a new entry if no matching entry is found`() {
        val result = fulfillmentSyncSettingsService.createOrUpdate(
            brandToken = BRAND_TOKEN,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configTypeToEnabled = mapOf(FulfillmentConfigType.INVENTORY_SYNC to true),
        ).single()

        with(result) {
            assertThat(token).isNotNull()
            assertThat(brandToken).isEqualTo("b_abc123")
            assertThat(fulfillmentVendor).isEqualTo(FulfillmentVendor.SHIPBOB)
            assertThat(configType).isEqualTo(FulfillmentConfigType.INVENTORY_SYNC)
            assertThat(enabled).isTrue()
        }
    }

    @Test
    fun `createOrUpdate updates an existing entry if a matching entry is found`() {
        val original = transactor.callPrimary { session ->
            dbFulfillmentSyncSettingsFactory.create(
                session = session,
                brandToken = BRAND_TOKEN,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.ORDER_SYNC,
                enabled = false,
            )
        }

        val updated = fulfillmentSyncSettingsService.createOrUpdate(
            brandToken = BRAND_TOKEN,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configTypeToEnabled = mapOf(FulfillmentConfigType.ORDER_SYNC to true),
        ).single()

        with(updated) {
            assertThat(token).isEqualTo(original.token.id)
            assertThat(brandToken).isEqualTo("b_abc123")
            assertThat(configType).isEqualTo(FulfillmentConfigType.ORDER_SYNC)
            assertThat(enabled).isTrue()
        }
    }

    @Test
    fun `isConfigEnabled returns true when config is enabled`() {
        fulfillmentSyncSettingsService.createOrUpdate(
            brandToken = BRAND_TOKEN,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configTypeToEnabled = mapOf(FulfillmentConfigType.PRODUCT_SYNC to true),
        )

        val result = fulfillmentSyncSettingsService.isConfigEnabled(
            brandToken = BRAND_TOKEN,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configType = FulfillmentConfigType.PRODUCT_SYNC,
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `isConfigEnabled returns false when config is disabled`() {
        fulfillmentSyncSettingsService.createOrUpdate(
            brandToken = BRAND_TOKEN,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configTypeToEnabled = mapOf(FulfillmentConfigType.INVENTORY_SYNC to false),
        )

        val result = fulfillmentSyncSettingsService.isConfigEnabled(
            brandToken = BRAND_TOKEN,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configType = FulfillmentConfigType.INVENTORY_SYNC,
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `isConfigEnabled returns false when no settings exist`() {
        val result = fulfillmentSyncSettingsService.isConfigEnabled(
            brandToken = "b_nonexistent".toToken(),
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configType = FulfillmentConfigType.PRODUCT_SYNC,
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `createDefaultsForOnboardingInSession creates all config types with correct defaults`() {
        transactor.callPrimary { session ->
            fulfillmentSyncSettingsService.createDefaultsForOnboardingInSession(
                session = session,
                brandToken = BRAND_TOKEN,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        }

        val settings = fulfillmentSyncSettingsService.listByBrandAndVendor(
            brandToken = BRAND_TOKEN,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
        )
        assertThat(settings).hasSize(FulfillmentSyncSettingsService.CONFIGURABLE_TYPES.size)

        val settingsMap = settings.associate { it.configType to it.enabled }
        FulfillmentTestHelper.assertDefaultConfigTypeEnablement(settingsMap)
    }

    @Test
    fun `createDefaultsForOnboardingInSession is idempotent`() {
        transactor.callPrimary { session ->
            fulfillmentSyncSettingsService.createDefaultsForOnboardingInSession(
                session = session,
                brandToken = BRAND_TOKEN,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        }

        transactor.callPrimary { session ->
            fulfillmentSyncSettingsService.createDefaultsForOnboardingInSession(
                session = session,
                brandToken = BRAND_TOKEN,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        }

        val settings = fulfillmentSyncSettingsService.listByBrandAndVendor(
            brandToken = BRAND_TOKEN,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
        )
        assertThat(settings).hasSize(FulfillmentSyncSettingsService.CONFIGURABLE_TYPES.size)
    }

    @Test
    fun `listByBrandAndVendor returns empty when no settings exist`() {
        val brandToken = Token.generate<BRAND>()

        val settings = fulfillmentSyncSettingsService.listByBrandAndVendor(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
        )

        assertThat(settings).isEmpty()
    }

    @Test
    fun `listByBrandAndVendor persists missing rows as disabled`() {
        val brandToken = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            dbFulfillmentSyncSettingsFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.PRODUCT_SYNC,
                enabled = true,
            )
        }
        val settings = fulfillmentSyncSettingsService.listByBrandAndVendor(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
        )
        val dbStoredRows = transactor.callPrimary { session ->
            FulfillmentSyncSettingsQueries.listByBrandAndVendor(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        }

        assertThat(settings).hasSize(FulfillmentSyncSettingsService.CONFIGURABLE_TYPES.size)
        val settingsMap = settings.associate { it.configType to it.enabled }
        FulfillmentTestHelper.assertDefaultConfigTypeEnablement(settingsMap)
        for (setting in settings) {
            assertThat(setting.token).isNotNull()
        }

        assertThat(dbStoredRows).hasSize(FulfillmentSyncSettingsService.CONFIGURABLE_TYPES.size)
        val dbStoredRowsMap = dbStoredRows.associate { it.configType to it.enabled }
        FulfillmentTestHelper.assertDefaultConfigTypeEnablement(dbStoredRowsMap)
    }

    @Test
    fun `filterBrandsWithConfigsEnabled returns only brands with all requested configs enabled`() {
        val bothEnabledBrand = Token.generate<BRAND>()
        val onlyProductSyncBrand = Token.generate<BRAND>()
        val prepackDisabledBrand = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            dbFulfillmentSyncSettingsFactory.create(
                session = session,
                brandToken = bothEnabledBrand,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.PRODUCT_SYNC,
                enabled = true,
            )
            dbFulfillmentSyncSettingsFactory.create(
                session = session,
                brandToken = bothEnabledBrand,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.PREPACK_SYNC,
                enabled = true,
            )
            dbFulfillmentSyncSettingsFactory.create(
                session = session,
                brandToken = onlyProductSyncBrand,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.PRODUCT_SYNC,
                enabled = true,
            )
            dbFulfillmentSyncSettingsFactory.create(
                session = session,
                brandToken = prepackDisabledBrand,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.PRODUCT_SYNC,
                enabled = true,
            )
            dbFulfillmentSyncSettingsFactory.create(
                session = session,
                brandToken = prepackDisabledBrand,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                configType = FulfillmentConfigType.PREPACK_SYNC,
                enabled = false,
            )
        }
        val result = fulfillmentSyncSettingsService.filterBrandsWithConfigsEnabled(
            brandTokens = setOf(bothEnabledBrand, onlyProductSyncBrand, prepackDisabledBrand),
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configTypes = setOf(FulfillmentConfigType.PRODUCT_SYNC, FulfillmentConfigType.PREPACK_SYNC),
        )

        assertThat(result).containsExactly(bothEnabledBrand)
    }
}
