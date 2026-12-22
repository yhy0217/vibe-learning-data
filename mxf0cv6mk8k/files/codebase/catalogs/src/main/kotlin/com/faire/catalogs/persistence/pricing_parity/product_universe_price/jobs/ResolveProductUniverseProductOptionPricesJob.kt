package com.faire.catalogs.persistence.pricing_parity.product_universe_price.jobs

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPrice
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.MqJob
import com.faire.persistence.Id

data class ResolveProductUniverseProductOptionPricesJob(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val brandToken: Token<BRAND>,
    @Deprecated("Retrieve retailPriceCents using productOptionPriceId")
    val retailPriceCents: Long? = null,
    @Deprecated("Retrieve currencyCode using productOptionPriceId")
    val currencyCode: String? = null,
    val productOptionPriceId: Id<DbCatalogProductOptionPrice>? = null,
) : MqJob
