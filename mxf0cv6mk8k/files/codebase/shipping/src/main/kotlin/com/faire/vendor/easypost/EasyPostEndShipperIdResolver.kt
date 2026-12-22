package com.faire.vendor.easypost

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.settings.Settings
import com.faire.settings.ShippingShipmentSetting.EASYPOST_END_SHIPPER_PER_BRAND_ENABLED
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class EasyPostEndShipperIdResolver @Inject constructor(
    private val settings: Settings,
) {
    fun findEndShipperId(session: ReadSession, brandToken: Token<BRAND>, addressToken: Token<ADDRESS>?): String? {
        return if (settings.get(EASYPOST_END_SHIPPER_PER_BRAND_ENABLED)) {
            EasyPostEndShipperQueries.findEndShipperIdByBrand(session = session, brandToken = brandToken)
        } else {
            EasyPostEndShipperQueries.findEndShipperIdByBrandAndAddress(
                session = session,
                brandToken = brandToken,
                addressToken = addressToken,
            )
        }
    }
}
