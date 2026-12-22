package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
interface RetailerLayoutCalculatorService {
    fun publishLayoutGenerationJobs(retailerToken: Token<RETAILER>, localeKey: LocaleKey)
}
