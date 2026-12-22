package com.faire.catalogs.products.service

import com.faire.api.BadRequestException
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.common.isTransient
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.service.ServiceException
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BULK_ACTIONS)
internal class ProductBatchUpdateFailureClassifier @Inject constructor(
    private val stringTranslator: StringTranslator,
) {
    fun classify(productToken: Token<PRODUCT>, ex: Exception): JobRun {
        val cause = (ex as? GeoRestrictionsWriteFailure)?.cause ?: ex
        fun resultMessage(message: String): String {
            return if (ex is GeoRestrictionsWriteFailure) geoRestrictionsMessage(message) else message
        }

        return when {
            cause is BadRequestException ->
                JobRun.skip(resultMessage(cause.message ?: "bad request"))

            cause is ServiceException -> {
                val localizedMessage =
                    cause.localizedMessage?.let { stringTranslator.get(it.localizationKey, *it.formatArgs) }
                JobRun.skip(resultMessage(localizedMessage ?: "service exception"))
            }

            isTransient(cause) ->
                JobRun.retry(resultMessage(failureMessage(productToken)), cause)

            else ->
                JobRun.abort(resultMessage(failureMessage(productToken)), cause)
        }
    }

    fun failureMessage(productToken: Token<PRODUCT>): String = "Could not update product $productToken"

    companion object {
        /** The bulk editor uses this prefix to associate a failure with the country availability column. */
        fun geoRestrictionsMessage(message: String): String = "Geo restrictions update failed: $message"
    }

    class GeoRestrictionsWriteFailure(override val cause: Exception) : RuntimeException(cause)
}
