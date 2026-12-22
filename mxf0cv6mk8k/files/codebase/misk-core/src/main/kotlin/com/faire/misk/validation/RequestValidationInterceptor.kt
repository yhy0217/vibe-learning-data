package com.faire.misk.validation

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.validation.InputValidationRolloutSettings.INPUT_VALIDATION_MONITOR_ONLY
import com.faire.misk.validation.InputValidationRolloutSettings.INPUT_VALIDATION_MONITOR_ONLY_REQUEST_MESSAGES
import com.faire.settings.Settings
import com.faire.validation.annotations.DisableInputValidation
import com.faire.validation.annotations.EnableInputValidation
import com.faire.validation.annotations.ValidationAnnotationResolver
import com.faire.validation.interceptor.ValidationExecutor
import com.faire.validation.interceptor.ValidationResultHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.ApplicationInterceptor
import misk.Chain
import misk.web.DispatchMechanism
import misk.web.RequestBody
import kotlin.reflect.full.findAnnotation

/**
 * Validates request bodies for both HTTP/Misk actions and gRPC calls.
 *
 * For HTTP/Misk actions: Looks for parameters annotated with @RequestBody
 * For gRPC calls: Uses the last parameter as the request body (following RpcRequestHolderInterceptor pattern)
 *
 * Whether a failure rejects the request or is only reported is decided per request by
 * [InputValidationRolloutSettings], so a service can install this interceptor and observe what enforcement
 * would reject before turning rejection on.
 */
@TagProductArea(ProductArea.INPUT_SANITIZATION)
class RequestValidationInterceptor internal constructor(
    private val validationExecutor: ValidationExecutor,
    private val validationResultHandler: ValidationResultHandler,
    private val settings: Settings,
    private val requestBodyArgIndex: Int,
    private val fieldErrors: Boolean,
) : ApplicationInterceptor {

    override fun intercept(chain: Chain): Any {
        val requestBody = chain.args.getOrNull(requestBodyArgIndex)

        if (requestBody == null) {
            return chain.proceed(chain.args)
        }

        val errors = validationExecutor.validate(requestBody)

        if (errors.isNotEmpty()) {
            val messageName = requestBody::class.simpleName ?: "UnknownType"
            validationResultHandler.handleValidationResult(
                messageName = messageName,
                enforce = shouldEnforce(messageName),
                errors = errors,
                fieldErrors = fieldErrors,
            )
        }

        // If no exception was thrown, proceed normally
        return chain.proceed(chain.args)
    }

    private fun shouldEnforce(messageName: String): Boolean =
        !settings.get(INPUT_VALIDATION_MONITOR_ONLY) &&
            messageName !in settings.get(INPUT_VALIDATION_MONITOR_ONLY_REQUEST_MESSAGES)

    @Singleton
    internal class Factory @Inject constructor(
        private val validationExecutor: ValidationExecutor,
        private val validationResultHandler: ValidationResultHandler,
        private val settings: Settings,
    ) : ApplicationInterceptor.Factory {
        override fun create(action: Action): ApplicationInterceptor? {
            val enableAnnotation = action.function.findAnnotation<EnableInputValidation>()
            val validationEnabled = ValidationAnnotationResolver.resolve(
                enableAnnotation = enableAnnotation,
                disableAnnotation = action.function.findAnnotation<DisableInputValidation>(),
            ) ?: false

            if (!validationEnabled) {
                return null
            }

            val requestBodyArgIndex = if (action.dispatchMechanism == DispatchMechanism.GRPC) {
                // For gRPC calls, the request body is the last parameter
                action.function.parameters.size - 1 // Last parameter index
            } else {
                // For HTTP/Misk actions, find the parameter with @RequestBody annotation
                action.function.parameters.indexOfFirst { it.annotations.contains(RequestBody()) }
            }

            if (requestBodyArgIndex < 0) {
                return null
            }

            // function parameter index has implicit this first
            return RequestValidationInterceptor(
                validationExecutor,
                validationResultHandler,
                settings,
                requestBodyArgIndex - 1,
                enableAnnotation?.fieldErrors == true,
            )
        }
    }
}
