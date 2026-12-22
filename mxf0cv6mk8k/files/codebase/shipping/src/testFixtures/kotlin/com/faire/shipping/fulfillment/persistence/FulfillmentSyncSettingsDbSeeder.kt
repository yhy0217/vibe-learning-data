package com.faire.shipping.fulfillment.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_SYNC_SETTINGS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentSyncSettings
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncSettingsDbSeeder @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val dbFulfillmentSyncSettingsFactory: DbFulfillmentSyncSettings.Factory,
) {
    fun seed(
        brandToken: Token<BRAND>,
        fulfillmentVendor: FulfillmentVendor = FulfillmentVendor.SHIPBOB,
        configType: FulfillmentConfigType = FulfillmentConfigType.PREPACK_SYNC,
        enabled: Boolean = true,
    ): Token<FULFILLMENT_SYNC_SETTINGS> = transactor.callPrimary { session ->
        dbFulfillmentSyncSettingsFactory.create(
            session = session,
            brandToken = brandToken,
            fulfillmentVendor = fulfillmentVendor,
            configType = configType,
            enabled = enabled,
        ).token
    }
}
