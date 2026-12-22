package com.faire.layout.faire_pay

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FairePaySetupCompleteLayoutRequest
import com.faire.proto.data.ViewLayout
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FAIRE_PAY)
class FairePaySetupCompleteLayoutFetcher @Inject internal constructor(
    private val fairePaySetupCompleteLayoutCompiler: FairePaySetupCompleteLayoutCompiler,
) {
    fun getPage(retailerToken: Token<RETAILER>): ViewLayout {
        return fairePaySetupCompleteLayoutCompiler.getSDUIPage(
            request = FairePaySetupCompleteLayoutRequest(),
            identifier = retailerToken.id,
        )
    }
}
