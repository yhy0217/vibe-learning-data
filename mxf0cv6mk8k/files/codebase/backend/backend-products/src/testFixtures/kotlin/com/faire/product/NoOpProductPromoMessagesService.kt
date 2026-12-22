package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class NoOpProductPromoMessagesService @Inject internal constructor() : ProductPromoMessagesService {
    override fun getProductInfoTextMessages(
        retailer: Retailer?,
        productToken: Token<PRODUCT>,
        brand: Brand,
    ): List<InformationMessage> = listOf()

    override fun getProductPromoMessages(
        retailer: Retailer?,
        productToken: Token<PRODUCT>,
        brand: Brand,
        brandMinimum: FaireMoney?,
        hideBrandPromoFreeShipping: Boolean,
        suppressBannersUnderAboveTheFoldRedesign: Boolean,
        hasExclusivityPromoMessage: Boolean,
        includeBrandPromoModalInfo: Boolean,
    ): ProductPromoMessagesAssembly = ProductPromoMessagesAssembly(
        messages = listOf(),
        exclusivitySlotOpen = false,
    )

    override fun getExclusivityPromoMessage(
        retailer: Retailer?,
        brand: Brand,
    ): InformationMessage? = null
}
