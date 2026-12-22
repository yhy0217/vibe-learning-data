package com.faire.vendor.ups.api

/** Exceptions for [UpsShipmentDocumentApiClient] */
internal class UpsDocumentsApiException(
    val errorType: ErrorType,
    val errorCode: String?,
    override val message: String?,
) : RuntimeException(message) {

    /** errorType's for [UpsDocumentsApiException] */
    enum class ErrorType {
        INVALID_FILE_CONTENT,
        INVALID_FILE_FORMAT,
        INVALID_DOC_TYPE,
        INVALID_FILE_NAME,
        INVALID_DOC_ID,
        UNKNOWN_REQUEST_ERROR,
        ;

        companion object {
            fun fromErrorCode(errorCode: String?): ErrorType {
                val errorType = when (errorCode) {
                    "9590003" -> INVALID_FILE_CONTENT
                    "9590004" -> INVALID_FILE_FORMAT
                    "9590005" -> INVALID_DOC_TYPE
                    "9590006" -> INVALID_FILE_NAME
                    "9590007" -> INVALID_DOC_ID
                    else -> UNKNOWN_REQUEST_ERROR
                }
                return errorType
            }
        }
    }
}
