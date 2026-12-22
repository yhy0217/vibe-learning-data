package com.faire.catalogs.products

import com.faire.catalogs.products.service.BrandProductCurrencyUpdater
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toJodaCurrencyUnit
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.currency.CurrencyUnit
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class UpdateBrandProductsCurrencyJob(
    val brandToken: Token<BRAND>,
    val targetCurrency: CurrencyUnit,
    val sourceCurrency: CurrencyUnit? = null,
) : MqJob

@Singleton
@TagProductArea(ProductArea.BRAND_ONBOARDING)
internal class UpdateBrandProductsCurrencyJobHandler @Inject constructor(
    private val brandProductCurrencyUpdater: BrandProductCurrencyUpdater,
) : JobHandler<UpdateBrandProductsCurrencyJob> {
    override fun handle(job: UpdateBrandProductsCurrencyJob): JobRun {
        brandProductCurrencyUpdater.changeBrandProductsCurrency(
            brandToken = job.brandToken,
            targetCurrency = job.targetCurrency.toJodaCurrencyUnit(),
            sourceCurrency = job.sourceCurrency?.toJodaCurrencyUnit(),
        )
        return JobRun.done()
    }
}
