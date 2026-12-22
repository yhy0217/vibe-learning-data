package com.faire.product.tariff_code

import com.faire.catalogs.products.getProductOptionsByProduct
import com.faire.catalogs.products.updateProductOption
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.product.task.TestTariffCodePredictor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ServiceEventTestTariffCodePredictor @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
) : TestTariffCodePredictor {
    override fun setPrediction(productToken: Token<PRODUCT>, tariffCode: String) {
        setPredictions(mapOf(productToken to tariffCode))
    }

    override fun setPredictions(predictions: Map<Token<PRODUCT>, String>) {
        for ((productToken, tariffCode) in predictions) {
            val productOptionTokens = serviceEventFixture.getProductOptionsByProduct(productToken).map { it.token }
            for (productOptionToken in productOptionTokens) {
                serviceEventFixture.updateProductOption(productOptionToken) { productOptionEvent ->
                    productOptionEvent.copy(predictedTariffCode = tariffCode)
                }
            }
        }
    }
}
