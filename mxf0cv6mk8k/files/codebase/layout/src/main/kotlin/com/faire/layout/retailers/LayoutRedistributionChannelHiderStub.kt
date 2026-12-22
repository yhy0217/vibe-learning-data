package com.faire.layout.retailers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.retailers.RedistributionChannelHider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class LayoutRedistributionChannelHiderStub @Inject constructor() : RedistributionChannelHider {
    override fun hideRedistributionChannels(retailerToken: Token<RETAILER>): Boolean = false
}
