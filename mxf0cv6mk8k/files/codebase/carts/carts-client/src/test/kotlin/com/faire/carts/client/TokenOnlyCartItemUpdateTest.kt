package com.faire.carts.client

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class TokenOnlyCartItemUpdateTest {
    private val storedIdentity = CartItemUpdateIdentity(
        productToken = "p_stored",
        productOptionToken = "po_stored",
        productCollectionToken = null,
        brandToken = "b_stored",
    )
    private val omittedIdentity = CartItemUpdateIdentity(
        productToken = null,
        productOptionToken = null,
        productCollectionToken = null,
        brandToken = null,
    )

    @Test
    fun `an identity is omitted only when every field is absent`() {
        assertThat(TokenOnlyCartItemUpdate.isIdentityOmitted(omittedIdentity)).isTrue()
        assertThat(TokenOnlyCartItemUpdate.isIdentityOmitted(storedIdentity)).isFalse()
        assertThat(
            TokenOnlyCartItemUpdate.isIdentityOmitted(omittedIdentity.copy(brandToken = "b_stored")),
        ).isFalse()
    }

    @Test
    fun `a tokened line that omits identity and supplies customizations is ambiguous`() {
        assertThat(
            TokenOnlyCartItemUpdate.isAmbiguous("ci_1", omittedIdentity, hasCustomizations = true),
        ).isTrue()
    }

    @Test
    fun `a line is not ambiguous without a token, without customizations or with an identity`() {
        assertThat(
            TokenOnlyCartItemUpdate.isAmbiguous(null, omittedIdentity, hasCustomizations = true),
        ).isFalse()
        assertThat(
            TokenOnlyCartItemUpdate.isAmbiguous("ci_1", omittedIdentity, hasCustomizations = false),
        ).isFalse()
        assertThat(
            TokenOnlyCartItemUpdate.isAmbiguous("ci_1", storedIdentity, hasCustomizations = true),
        ).isFalse()
    }

    @Test
    fun `the stored line is needed to fill an omitted identity or to resolve a customization-free update`() {
        assertThat(
            TokenOnlyCartItemUpdate.needsStoredLine("ci_1", omittedIdentity, hasCustomizations = false),
        ).isTrue()
        assertThat(
            TokenOnlyCartItemUpdate.needsStoredLine("ci_1", omittedIdentity, hasCustomizations = true),
        ).isTrue()
        assertThat(
            TokenOnlyCartItemUpdate.needsStoredLine("ci_1", storedIdentity, hasCustomizations = false),
        ).isTrue()
    }

    @Test
    fun `the stored line is not needed for a new line or a fully specified customized line`() {
        assertThat(
            TokenOnlyCartItemUpdate.needsStoredLine(null, storedIdentity, hasCustomizations = false),
        ).isFalse()
        assertThat(
            TokenOnlyCartItemUpdate.needsStoredLine("ci_1", storedIdentity, hasCustomizations = true),
        ).isFalse()
    }

    @Test
    fun `replication resolves from the stored line whenever the product option is absent`() {
        assertThat(
            TokenOnlyCartItemUpdate.needsStoredLineForReplication("ci_1", omittedIdentity),
        ).isTrue()
        // A partial identity still hides which option the update touches.
        assertThat(
            TokenOnlyCartItemUpdate.needsStoredLineForReplication(
                "ci_1",
                omittedIdentity.copy(brandToken = "b_stored"),
            ),
        ).isTrue()
    }

    @Test
    fun `replication does not resolve from the stored line without a token or with a product option`() {
        assertThat(
            TokenOnlyCartItemUpdate.needsStoredLineForReplication(null, omittedIdentity),
        ).isFalse()
        assertThat(
            TokenOnlyCartItemUpdate.needsStoredLineForReplication("ci_1", storedIdentity),
        ).isFalse()
    }

    @Test
    fun `an absent or equal identity is the same line`() {
        assertThat(TokenOnlyCartItemUpdate.isSameLine(omittedIdentity, storedIdentity)).isTrue()
        assertThat(TokenOnlyCartItemUpdate.isSameLine(storedIdentity, storedIdentity)).isTrue()
        assertThat(
            TokenOnlyCartItemUpdate.isSameLine(
                CartItemUpdateIdentity(
                    productToken = null,
                    productOptionToken = "po_stored",
                    productCollectionToken = null,
                    brandToken = null,
                ),
                storedIdentity,
            ),
        ).isTrue()
    }

    @Test
    fun `any differing identity field is a variant swap`() {
        assertThat(
            TokenOnlyCartItemUpdate.isSameLine(storedIdentity.copy(productOptionToken = "po_other"), storedIdentity),
        ).isFalse()
        assertThat(
            TokenOnlyCartItemUpdate.isSameLine(storedIdentity.copy(productToken = "p_other"), storedIdentity),
        ).isFalse()
        assertThat(
            TokenOnlyCartItemUpdate.isSameLine(storedIdentity.copy(brandToken = "b_other"), storedIdentity),
        ).isFalse()
        assertThat(
            TokenOnlyCartItemUpdate.isSameLine(storedIdentity.copy(productCollectionToken = "pp_other"), storedIdentity),
        ).isFalse()
    }
}
