package com.faire.brand

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.session.SessionData
import com.faire.proto.data.Brand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class CanMessageBrandChecker @Inject internal constructor() {
    fun canMessageBrand(sessionData: SessionData, brand: Brand): Boolean {
        val brandToken = brand.token!!.toToken<BRAND>()

        if (sessionData.brandToken == brandToken) return true // always enable chat for brand previewing their shop

        if (brand.active != true) return false // cannot message inactive brands
        if (brand.hideChat == true) return false // cannot message if brand has disabled chat
        if (sessionData.retailerToken == null) return false // chat is disabled for logged out users

        return true
    }
}
