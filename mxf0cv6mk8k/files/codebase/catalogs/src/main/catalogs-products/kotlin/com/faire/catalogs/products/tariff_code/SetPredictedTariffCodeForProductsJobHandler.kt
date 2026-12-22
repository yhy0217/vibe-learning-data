package com.faire.catalogs.products.tariff_code

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.tariff_code.jobs.SetPredictedTariffCodeForProductsJob
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.nullIfBlank
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.taxes.TariffCodeFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCTS)

@Singleton
@TagProductArea(ProductArea.PRODUCTS)
internal class SetPredictedTariffCodeForProductsJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val productFetcher: CatalogProductFetcher,
    private val tariffCodeFetcher: TariffCodeFetcher,
) : JobHandler<SetPredictedTariffCodeForProductsJob> {
    override fun handle(job: SetPredictedTariffCodeForProductsJob): JobRun {
        for (predictedProducts in job.productsWithTariffCodes.chunked(10)) {
            updatePredictedTariffCodes(predictedProducts)
        }
        return JobRun.done()
    }

    private fun updatePredictedTariffCodes(predictedProducts: List<Pair<Token<PRODUCT>, String>>) {
        transactor.callPrimary { session ->
            val validatedTariffCodes = mutableMapOf<String, Boolean>()
            for ((productToken, tariffCode) in predictedProducts) {
                val isKnownTariffCode = validatedTariffCodes.getOrPut(tariffCode.nullIfBlank() ?: continue) {
                    tariffCodeFetcher.getKnownTariffCode(tariffCode)?.valid != false
                }
                if (!isKnownTariffCode) {
                    logger.warn("Predicted Tariff code $tariffCode is invalid")
                    continue
                }

                val dbProduct = productFetcher.findMutableByTokenOrNull(session, productToken)
                if (dbProduct != null) {
                    setOptionTariffCodes(session, dbProduct, tariffCode)
                } else {
                    logger.warn("Couldn't find $productToken")
                }
            }
        }
    }

    private fun setOptionTariffCodes(session: WriteSession, dbProduct: DbCatalogProduct, tariffCode: String) {
        for (dbProductOption in dbProduct.getNonDeletedOptions()) {
            if (tariffCode != dbProductOption.predictedTariffCode) {
                dbProductOption.predictedTariffCode = tariffCode
                session.update(dbProductOption)
            }
        }
    }
}
