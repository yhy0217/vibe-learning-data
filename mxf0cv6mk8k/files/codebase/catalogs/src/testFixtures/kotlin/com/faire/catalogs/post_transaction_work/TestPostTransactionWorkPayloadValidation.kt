@file:TagProductArea(ProductArea.COCKROACH_DB)

package com.faire.catalogs.post_transaction_work

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.owned_tokens.SimpleFakeOwnedTokenHandlerServiceModule
import com.faire.validation.interceptor.RealValidationExecutor
import com.faire.validation.interceptor.ValidationExecutor
import com.google.inject.Guice
import com.google.inject.Module

/** Builds the core-validation-backed [PostTransactionWorkPayloadValidation] for tests that construct publishers. */
object TestPostTransactionWorkPayloadValidation {
    fun create(): PostTransactionWorkPayloadValidation {
        val validationModule = Module { binder ->
            binder.bind(ValidationExecutor::class.java).to(RealValidationExecutor::class.java)
        }
        return Guice.createInjector(SimpleFakeOwnedTokenHandlerServiceModule(), validationModule)
            .getInstance(PostTransactionWorkPayloadValidation::class.java)
    }
}
