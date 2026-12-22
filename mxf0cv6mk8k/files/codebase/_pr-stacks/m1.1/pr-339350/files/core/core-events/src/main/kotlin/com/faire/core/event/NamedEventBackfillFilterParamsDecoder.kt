package com.faire.core.event

import com.faire.api.ApiException
import com.faire.validation.interceptor.ValidationExecutor
import com.faire.validation.models.ValidationError
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.Moshi
import com.squareup.wire.Message
import com.squareup.wire.WireJsonAdapterFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.io.IOException
import kotlin.reflect.KClass

private const val FILTER_PARAMS_JSON_FIELD = "filterParamsJson"

/**
 * Decodes JSON-encoded Wire proto parameters for a [NamedEventBackfillFilter] and validates them
 * with Faire's proto validator, failing fast with [com.faire.api.BadRequestException].
 */
@Singleton
class NamedEventBackfillFilterParamsDecoder @Inject internal constructor(
    private val validationExecutor: ValidationExecutor,
) {
    private val moshi: Moshi = Moshi.Builder()
        .add(WireJsonAdapterFactory())
        .build()

    fun <M : Message<M, *>> decodeAndValidate(
        filter: NamedEventBackfillFilter<*, *, M>,
        filterParamsJson: String,
    ): M = decodeAndValidate(filter.parametersClass, filterParamsJson)

    fun <M : Message<M, *>> decodeAndValidate(
        parametersClass: KClass<M>,
        filterParamsJson: String,
    ): M {
        val messageName = parametersClass.simpleName ?: parametersClass.java.simpleName
        if (filterParamsJson.isBlank()) {
            throw ApiException.badRequest(
                message = "$FILTER_PARAMS_JSON_FIELD must not be blank",
                fieldName = FILTER_PARAMS_JSON_FIELD,
            )
        }

        val decoded = try {
            moshi.adapter(parametersClass.java).failOnUnknown().fromJson(filterParamsJson)
        } catch (e: JsonDataException) {
            throw ApiException.badRequest(
                message = "Invalid $FILTER_PARAMS_JSON_FIELD for $messageName: ${e.message}",
                fieldName = FILTER_PARAMS_JSON_FIELD,
            )
        } catch (e: IOException) {
            throw ApiException.badRequest(
                message = "Invalid $FILTER_PARAMS_JSON_FIELD for $messageName: ${e.message}",
                fieldName = FILTER_PARAMS_JSON_FIELD,
            )
        } ?: throw ApiException.badRequest(
            message = "$FILTER_PARAMS_JSON_FIELD must not decode to null for $messageName",
            fieldName = FILTER_PARAMS_JSON_FIELD,
        )

        val validationErrors = validationExecutor.validate(decoded)
        if (validationErrors.isNotEmpty()) {
            val formattedErrors = validationErrors.joinToString(", ") { formatValidationError(it) }
            throw ApiException.badRequest(
                message = "Invalid $FILTER_PARAMS_JSON_FIELD for $messageName: $formattedErrors",
                fieldName = FILTER_PARAMS_JSON_FIELD,
            )
        }

        return decoded
    }

    private fun formatValidationError(error: ValidationError): String = when (error) {
        is ValidationError.RequiredFieldMissing -> "${error.field}: required"
        is ValidationError.TooShort -> "${error.field}: must be at least ${error.min}"
        is ValidationError.TooLong -> "${error.field}: must be at most ${error.max}"
        is ValidationError.BelowMinimum -> "${error.field}: must be at least ${error.minimum}"
        is ValidationError.AboveMaximum -> "${error.field}: must be at most ${error.maximum}"
        is ValidationError.InvalidFormat -> "${error.field}: invalid format (${error.format})"
        is ValidationError.MockError -> "${error.field}: ${error.reason}"
        is ValidationError.SystemError -> "${error.field}: ${error.message}"
    }
}
