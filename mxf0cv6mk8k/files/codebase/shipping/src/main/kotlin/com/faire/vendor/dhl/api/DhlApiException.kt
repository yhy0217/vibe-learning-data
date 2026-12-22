package com.faire.vendor.dhl.api

import com.faire.proto.dhl.DhlErrorResponse

/**
 * This exception is thrown for failed API call to DHL.
 */
internal class DhlApiException private constructor(
    val instance: String?,
    val detail: String?,
    val title: String?,
    val additionalDetails: List<String>?,
    val status: String?,
    val errorCode: String?,
    override val message: String?,
    val errorMessageData: ErrorMessageData?,
) : RuntimeException(message) {

    /**
     * Factory companion object for [DhlApiException].
     */
    companion object {
        fun fromDhlErrorResponse(dhlErrorResponse: DhlErrorResponse?): DhlApiException {
            val (errorCode, errorMessageData) = parseDetail(dhlErrorResponse?.detail)
            return DhlApiException(
                instance = dhlErrorResponse?.instance,
                detail = dhlErrorResponse?.detail,
                title = dhlErrorResponse?.title,
                additionalDetails = dhlErrorResponse?.additionalDetails,
                status = dhlErrorResponse?.status,
                message = dhlErrorResponse?.message,
                errorCode = errorCode,
                errorMessageData = errorMessageData,
            )
        }

        private fun parseDetail(detail: String?): Pair<String?, ErrorMessageData?> {
            val errorCode = detail?.substringBefore(":")
            val errorMessageData = if (errorCode == "5005") {
                parseStartAndEndTimes(detail)
            } else {
                null
            }
            return errorCode to errorMessageData
        }

        private fun parseStartAndEndTimes(errorMessage: String?): ErrorMessageData? {
            val errorCode = errorMessage?.substringBefore(":")
            val startTime = errorMessage?.substringAfter("between '")?.substringBefore("'")
            val endTime = errorMessage?.substringAfter("and '")?.substringBefore("'")
            return if (errorCode != null && startTime != null && endTime != null) {
                ErrorMessageData(errorCode, startTime, endTime)
            } else {
                null
            }
        }
    }
}

/**
 * Data needed for localized error message passed to client
 */
internal class ErrorMessageData(
    val errorCode: String,
    val start: String,
    val end: String,
)
