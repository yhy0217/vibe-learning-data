package com.faire.catalogs.products.sync.jobs

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.MqJob

/** One page of option tokens from [RecomputeBrandInventorySignalsJob] fan-out. */
internal data class RecomputeBrandInventorySignalsPageJob(
    val brandToken: Token<BRAND>,
    val productOptionTokens: List<Token<PRODUCT_OPTION>>,
) : MqJob
