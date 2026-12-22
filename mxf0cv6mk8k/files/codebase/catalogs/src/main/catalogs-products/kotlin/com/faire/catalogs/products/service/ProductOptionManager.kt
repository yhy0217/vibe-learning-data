package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.retailers.internal_service.InternalGetProductOptionsLocalizedDataRequest
import com.faire.retailers.internal_service.InternalGetProductOptionsLocalizedDataResponse
import com.faire.retailers.internal_service.InternalGetProductOptionsLocalizedDataResponse.ProductOptionLocalizedData.LocaleKeyVariationFieldsPair
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART)

/**
 * Product Option related helper functions for catalogs service.
 */
@Singleton
internal class ProductOptionManager @Inject internal constructor(
    private val transactor: Transactor,
    private val env: Env,
) {
    internal fun getProductOptionsLocalizedData(
        request: InternalGetProductOptionsLocalizedDataRequest,
    ): InternalGetProductOptionsLocalizedDataResponse {
        val productOptionTokens = request.productOptionTokens.mapToSet { it.toToken<PRODUCT_OPTION>() }

        return transactor.callPrimaryReadOnly { session ->
            val dbProductOptions = ProductOptionQueries.findByTokens(session, productOptionTokens)

            if (env.isStagingOrPrerelease) {
                logger.info(
                    "ProductOptionManager found dbProductOptions: ${dbProductOptions.map { it.token }},\n" +
                        "from brand: ${dbProductOptions.take(1).map { it.brandToken }}\n" +
                        "requested productOptions: $productOptionTokens,\n" +
                        "requested version: ${request.version}",
                )
            }

            // version mismatch, return nothing
            if (request.version != null && dbProductOptions.first().product?.variationMap?.version != request.version) {
                logger.info("ProductOptionManager version mismatch, returning empty response")
                return@callPrimaryReadOnly InternalGetProductOptionsLocalizedDataResponse(mapOf(), null)
            }

            val localizedData = dbProductOptions.associateBy(
                keySelector = { dbProductOption -> dbProductOption.token.id },
                valueTransform = { dbProductOption ->
                    val entry = dbProductOption.getVariationFieldsByLocale().map { (localeKey, variationFields) ->
                        val value =
                            InternalGetProductOptionsLocalizedDataResponse.ProductOptionLocalizedData.VariationFields(
                                styleName = variationFields.styleName,
                                styleGroupName = variationFields.styleGroupName,
                            )
                        LocaleKeyVariationFieldsPair(localeKey.toProto(), value)
                    }
                    InternalGetProductOptionsLocalizedDataResponse.ProductOptionLocalizedData(entry)
                },
            )

            if (env.isStagingOrPrerelease) {
                logger.info("ProductOptionManager localizedData: $localizedData")
            }

            InternalGetProductOptionsLocalizedDataResponse(
                productOptionLocalizedData = localizedData,
                version = dbProductOptions.first().product?.variationMap?.version,
            )
        }
    }
}
