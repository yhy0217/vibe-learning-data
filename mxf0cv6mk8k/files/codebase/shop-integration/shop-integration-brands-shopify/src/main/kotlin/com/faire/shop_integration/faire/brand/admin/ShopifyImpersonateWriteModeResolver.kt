package com.faire.shop_integration.faire.brand.admin

import com.faire.capabilities.proto.CapabilityEnum
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.writemode.WriteMode
import com.faire.writemode.WriteMode.WRITE_MODE_RO
import com.faire.writemode.WriteMode.WRITE_MODE_RW
import com.faire.writemode.WriteMode.WRITE_MODE_UNKNOWN

@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal object ShopifyImpersonateWriteModeResolver {
    /**
     * A session always starts read-only, so a start never grants more than the requested mode implies. Only a re-mint
     * from an existing token can change the mode, and an absent or unknown request mode leaves it untouched.
     */
    fun resolveGrantedWriteMode(requestedWriteMode: WriteMode?, priorWriteMode: WriteMode?): WriteMode {
        if (priorWriteMode == null) {
            return WRITE_MODE_RO
        }
        return listOfNotNull(requestedWriteMode, priorWriteMode)
            .firstOrNull { it != WRITE_MODE_UNKNOWN }
            ?: WRITE_MODE_RO
    }

    fun requiredCapability(writeMode: WriteMode): CapabilityEnum {
        return when (writeMode) {
            WRITE_MODE_RW -> CapabilityEnum.IMPERSONATE_SHOPIFY_APP
            WRITE_MODE_RO, WRITE_MODE_UNKNOWN -> CapabilityEnum.IMPERSONATE_SHOPIFY_APP_READ_ONLY
        }
    }
}
