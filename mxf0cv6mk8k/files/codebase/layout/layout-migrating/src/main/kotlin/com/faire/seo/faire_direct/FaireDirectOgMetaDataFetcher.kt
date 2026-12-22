package com.faire.seo.faire_direct

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.layout.seo.OpenGraphMetaData

interface FaireDirectOgMetaDataFetcher {
    fun getFaireDirectOgMetaData(
        brandToken: Token<BRAND>,
        brandAlias: String,
    ): OpenGraphMetaData?
}
