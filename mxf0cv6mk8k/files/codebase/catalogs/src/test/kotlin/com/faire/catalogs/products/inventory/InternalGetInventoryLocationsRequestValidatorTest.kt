package com.faire.catalogs.products.inventory

import com.faire.api.isBadRequest
import com.faire.catalogs.proto.inventory.InternalGetInventoryLocationsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.InventoryLocation
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INTERNAL_API_INVENTORY)
internal class InternalGetInventoryLocationsRequestValidatorTest {
    private val validator = InternalGetInventoryLocationsRequestValidator()

    @Test
    fun `returns the requested brand token`() {
        val brandToken = Token.generate<BRAND>()

        val result = validator.validateRequestMetadata(
            InternalGetInventoryLocationsRequest(brandToken = brandToken.id),
        )

        assertThat(result).isEqualTo(brandToken)
    }

    @Test
    fun `accepts a specified managedBy`() {
        val brandToken = Token.generate<BRAND>()

        val result = validator.validateRequestMetadata(
            InternalGetInventoryLocationsRequest(
                brandToken = brandToken.id,
                managedBy = InventoryLocation.ManagedBy.FAIRE,
            ),
        )

        assertThat(result).isEqualTo(brandToken)
    }

    @Test
    fun `rejects an unknown managedBy`() {
        assertThatThrownBy {
            validator.validateRequestMetadata(
                InternalGetInventoryLocationsRequest(
                    brandToken = Token.generate<BRAND>().id,
                    managedBy = InventoryLocation.ManagedBy.MANAGED_BY_UNKNOWN,
                ),
            )
        }.isBadRequest("managedBy must not be MANAGED_BY_UNKNOWN")
    }

    @Test
    fun `rejects a request with no brand token`() {
        assertThatThrownBy {
            validator.validateRequestMetadata(InternalGetInventoryLocationsRequest())
        }.isBadRequest("Must provide a valid BRAND token")
    }

    @Test
    fun `rejects a token that is not a brand token`() {
        assertThatThrownBy {
            validator.validateRequestMetadata(
                InternalGetInventoryLocationsRequest(brandToken = "not-a-token"),
            )
        }.isBadRequest("not-a-token is not a valid BRAND token")
    }
}
