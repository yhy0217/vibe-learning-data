package com.faire.catalogs.products.wholesale.jobs

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.MqJob
import com.faire.proto.product.PriceRegion

internal data class PublishProductOptionWholesalePriceChangedEventJob(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val priceRegion: PriceRegion,
    val oldWholesalePriceCents: Long?,
    val newWholesalePriceCents: Long,
    val currencyCode: String,
) : MqJob
