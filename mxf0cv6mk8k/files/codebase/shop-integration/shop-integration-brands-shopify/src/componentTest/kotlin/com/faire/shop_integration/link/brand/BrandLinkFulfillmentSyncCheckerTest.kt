package com.faire.shop_integration.link.brand

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.toId
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106
import com.faire.shop_integration.FulfillmentSyncPreference
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_OFF
import com.faire.shop_integration.FulfillmentSyncPreference.FULFILLMENT_SYNC_PREFERENCE_UNKNOWN
import com.faire.shop_integration.faire.brand.DbFaireBrand
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
internal class BrandLinkFulfillmentSyncCheckerTest {
    private val settings = mockk<Settings>()
    private val session = mockk<ReadSession>()

    private val checker = BrandLinkFulfillmentSyncChecker(settings = settings)

    private val brandToken = "b_123".toToken<BRAND>()
    private val posLinkId = 999.toId<DbPosLink>()

    @BeforeEach
    fun setUp() {
        mockkObject(BrandLinkQueries)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(BrandLinkQueries)
    }

    @Test
    fun `syncs fulfillments when the brand pulls fulfillments from the integration into Faire`() {
        givenBrandLink(preference = FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE)
        givenFulfillmentSyncSetting(enabled = true)

        assertThat(checker.isIntegrationToFaireSyncEnabled(session, posLinkId)).isTrue()
    }

    @Test
    fun `syncs fulfillments when the brand syncs fulfillments in both directions`() {
        givenBrandLink(preference = FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE)
        givenFulfillmentSyncSetting(enabled = true)

        assertThat(checker.isIntegrationToFaireSyncEnabled(session, posLinkId)).isTrue()
    }

    @Test
    fun `does not sync fulfillments when the brand only pushes fulfillments from Faire to the integration`() {
        givenBrandLink(preference = FULFILLMENT_SYNC_FAIRE_TO_INTEGRATION)
        givenFulfillmentSyncSetting(enabled = true)

        assertThat(checker.isIntegrationToFaireSyncEnabled(session, posLinkId)).isFalse()
    }

    @Test
    fun `does not sync fulfillments when the brand turned fulfillment sync off`() {
        givenBrandLink(preference = FULFILLMENT_SYNC_OFF)
        givenFulfillmentSyncSetting(enabled = true)

        assertThat(checker.isIntegrationToFaireSyncEnabled(session, posLinkId)).isFalse()
    }

    @Test
    fun `does not sync fulfillments when the brand has no fulfillment sync preference`() {
        givenBrandLink(preference = FULFILLMENT_SYNC_PREFERENCE_UNKNOWN)
        givenFulfillmentSyncSetting(enabled = true)

        assertThat(checker.isIntegrationToFaireSyncEnabled(session, posLinkId)).isFalse()
    }

    @Test
    fun `does not sync fulfillments when the fulfillment sync setting is disabled for the brand`() {
        givenBrandLink(preference = FULFILLMENT_SYNC_INTEGRATION_TO_FAIRE)
        givenFulfillmentSyncSetting(enabled = false)

        assertThat(checker.isIntegrationToFaireSyncEnabled(session, posLinkId)).isFalse()
    }

    @Test
    fun `does not sync fulfillments when the pos link has no active brand link`() {
        every { BrandLinkQueries.findActiveByPosLinkId(session, posLinkId) } returns null

        assertThat(checker.isIntegrationToFaireSyncEnabled(session, posLinkId)).isFalse()
    }

    private fun givenBrandLink(preference: FulfillmentSyncPreference) {
        val faireBrand = mockk<DbFaireBrand>(relaxed = true) {
            every { token } returns brandToken
        }
        val brandLink = mockk<DbBrandLink>(relaxed = true) {
            every { faire_brand } returns faireBrand
            every { fulfillmentSyncPreference } returns preference
        }
        every { BrandLinkQueries.findActiveByPosLinkId(session, posLinkId) } returns brandLink
    }

    private fun givenFulfillmentSyncSetting(enabled: Boolean) {
        every { settings.get(brandToken, ENABLE_SHOPIFY_FULFILLMENT_SYNC_260106) } returns enabled
    }
}
