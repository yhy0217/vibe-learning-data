package com.faire.catalogs.products.tariff_code

import com.faire.catalogs.products.tariff_code.task.UpdatePredictedTariffCodesTask
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.env.Env
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.product.task.TestTariffCodePredictor
import com.faire.tasks.TestTaskRunner
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealTestTariffCodePredictor @Inject internal constructor(
    private val taskRunner: TestTaskRunner,
    private val s3Client: S3Client,
    private val env: Env,
) : TestTariffCodePredictor {
    override fun setPrediction(productToken: Token<PRODUCT>, tariffCode: String) {
        setPredictions(mapOf(productToken to tariffCode))
    }

    override fun setPredictions(predictions: Map<Token<PRODUCT>, String>) {
        s3Client.put(
            S3Buckets.getAnalyticsBucket(env),
            UpdatePredictedTariffCodesTask.PRODUCT_HS_CODE_PREDICTIONS_PATH,
            predictions.entries.joinToString("\n") { (productToken, tariffCode) ->
                "$productToken\t$tariffCode"
            } + "\n",
        )
        taskRunner.runTask<UpdatePredictedTariffCodesTask>()
    }
}
