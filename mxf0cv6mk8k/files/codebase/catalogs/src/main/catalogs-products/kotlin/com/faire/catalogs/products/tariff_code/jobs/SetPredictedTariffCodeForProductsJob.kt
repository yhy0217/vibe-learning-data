package com.faire.catalogs.products.tariff_code.jobs

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.MqJob

internal data class SetPredictedTariffCodeForProductsJob(
    val productsWithTariffCodes: List<Pair<Token<PRODUCT>, String>>,
) : MqJob
