package com.faire.shipping.fulfillment

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.SecretString
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCredentials
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
class FulfillmentTestHelper @Inject internal constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val dbFulfillmentCredentialsFactory: DbFulfillmentCredentials.Factory,
    private val fulfillmentSyncSettingsService: FulfillmentSyncSettingsService,
    private val clock: Clock,
) {
    fun simulateBrandOnboarding(
        brandToken: Token<BRAND>,
        vendorChannelId: String? = null,
        refreshTokenExpiresAt: DateTime = clock.currentDateTime().plusDays(30),
    ) {
        // Seeds via the non-routing session-based overloads, since this shared setup runs outside an action scope.
        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("valid_access_token"),
                refreshToken = SecretString("valid_refresh_token"),
                accessTokenExpiresAt = clock.currentDateTime().plusSeconds(3600),
                refreshTokenExpiresAt = refreshTokenExpiresAt,
                vendorChannelId = vendorChannelId,
            )
            FulfillmentSyncSettingsService.CONFIGURABLE_TYPES.forEach { configType ->
                fulfillmentSyncSettingsService.createOrUpdate(
                    session = session,
                    brandToken = brandToken,
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    configType = configType,
                    enabled = true,
                )
            }
        }
    }

    companion object {
        fun assertDefaultConfigTypeEnablement(settingsMap: Map<out FulfillmentConfigType?, Boolean?>) {
            assertThat(settingsMap[FulfillmentConfigType.PRODUCT_SYNC]).isTrue()
            assertThat(settingsMap[FulfillmentConfigType.INVENTORY_SYNC]).isFalse()
            assertThat(settingsMap[FulfillmentConfigType.ORDER_SYNC]).isFalse()
            assertThat(settingsMap[FulfillmentConfigType.SHIPMENT_TRACKING_SYNC]).isFalse()
            assertThat(settingsMap[FulfillmentConfigType.MEASUREMENTS_SYNC]).isFalse()
            assertThat(settingsMap[FulfillmentConfigType.INBOUND_SHIPMENT_SYNC]).isFalse()
            assertThat(settingsMap[FulfillmentConfigType.PREPACK_SYNC]).isFalse()
        }
    }
}
