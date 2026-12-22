@file:TagProductArea(ProductArea.COCKROACH_DB)

package com.faire.catalogs.post_transaction_work

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.validation.interceptor.ValidationExecutor
import com.faire.validation.registry.ValidationRegistry
import com.faire.validation.rules.OwnedTokenValidator
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KClass
import kotlin.reflect.jvm.jvmErasure

/**
 * Applies the `faire.validation` and `(.faire.common.tokenType)` rules that endpoints enforce to post-transaction
 * work payloads, through core-validation's [ValidationExecutor].
 *
 * `ownedToken` rules are rejected when a queue is prepared: owned tokens are signed for the caller's session, which a
 * payload does not carry to the worker.
 */
@Singleton
class PostTransactionWorkPayloadValidation @Inject internal constructor(
    private val validationExecutor: ValidationExecutor,
    private val validationRegistry: ValidationRegistry,
) {
    /** Discovers the rules for [payloadClass] and its nested messages ahead of the first publish. */
    internal fun prepare(payloadClass: KClass<*>) {
        // Recurses into nested message types; the set tracks visited classes so recursive protos terminate.
        prepare(payloadClass, mutableSetOf())
    }

    internal fun requireValid(payload: Message<*, *>) {
        val errors = validationExecutor.validate(payload)
        require(errors.isEmpty()) { "${payload::class.simpleName} failed validation: $errors" }
    }

    private fun prepare(messageClass: KClass<*>, prepared: MutableSet<KClass<*>>) {
        if (!prepared.add(messageClass)) return
        val info = validationRegistry.getProtoValidationInfo(messageClass)
        for ((fieldPath, validators) in info.fieldValidations.fieldToValidators) {
            require(validators.none { it is OwnedTokenValidator }) {
                "${messageClass.simpleName}.${fieldPath.toFieldName()} has an ownedToken rule, which needs a request " +
                    "session; post-transaction work payloads must carry plain tokens"
            }
        }
        for (property in info.recursiveValidationProperties) {
            val nestedType = property.returnType.arguments.lastOrNull()?.type ?: property.returnType
            prepare(nestedType.jvmErasure, prepared)
        }
    }
}
