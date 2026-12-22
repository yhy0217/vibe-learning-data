package com.faire.carts.api

import com.faire.api.isInstanceOf
import com.faire.carts.exceptions.CartServiceException
import org.assertj.core.api.AbstractThrowableAssert
import org.assertj.core.api.Assertions.assertThat

internal fun AbstractThrowableAssert<*, *>.isCartsException(
    type: CartServiceException.Type,
    assertLocalizationKeyExists: Boolean = false,
    additionalCheck: (cartException: CartServiceException) -> Unit = {},
): AbstractThrowableAssert<*, *> {
    return isInstanceOf<CartServiceException>()
        .satisfies { exception ->
            val castedException = exception as CartServiceException
            assertThat(castedException.type).isEqualTo(type)

            if (assertLocalizationKeyExists) {
                assertThat(castedException.localizedMessage?.localizationKey).isNotNull()
                assertThat(castedException.localizedMessage!!.localizationKey)
                    .isEqualTo(castedException.type.localizationKey!!)
            }

            additionalCheck(castedException)
        }
}
