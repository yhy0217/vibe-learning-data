package com.faire.misk.validation

import com.faire.validation.interceptor.ValidationExecutor
import com.faire.validation.models.ValidationError
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class FakeValidationExecutor @Inject constructor() : ValidationExecutor {
    var throwValidationException: Boolean = false

    override fun validate(message: Any): List<ValidationError> {
        if (throwValidationException) {
            return listOf(
                ValidationError.MockError("test", "This is a test"),
            )
        } else {
            return listOf()
        }
    }
}
