package com.faire.carts.client

/**
 * The identity fields of one line in an update-cart request. Callers may leave them out and name the line by its cart
 * item token alone, in which case the carts service fills them in from the stored line.
 */
data class CartItemUpdateIdentity(
    val productToken: String?,
    val productOptionToken: String?,
    val productCollectionToken: String?,
    val brandToken: String?,
)

/**
 * The single place that decides what an update-cart line means when it carries a cart item token. The carts action,
 * [com.faire.carts.v2.CartsUpdateCartRequestProcessor] and the test emulator all route through here so the contract
 * cannot drift between them.
 */
object TokenOnlyCartItemUpdate {
    fun isIdentityOmitted(identity: CartItemUpdateIdentity): Boolean {
        return identity.productToken == null &&
            identity.productOptionToken == null &&
            identity.productCollectionToken == null &&
            identity.brandToken == null
    }

    /**
     * A line that names an existing cart item, omits its identity and still supplies customizations is ambiguous:
     * there is no way to tell whether the caller means to replace the stored customizations or is describing a
     * different line, so it is rejected.
     */
    fun isAmbiguous(token: String?, identity: CartItemUpdateIdentity, hasCustomizations: Boolean): Boolean {
        return token != null && isIdentityOmitted(identity) && hasCustomizations
    }

    /**
     * Whether the stored line has to be read to resolve this update: either to fill in an omitted identity, or to
     * tell a quantity-only update of a customized line apart from a variant swap.
     */
    fun needsStoredLine(token: String?, identity: CartItemUpdateIdentity, hasCustomizations: Boolean): Boolean {
        return token != null && (isIdentityOmitted(identity) || !hasCustomizations)
    }

    /**
     * Whether the product option this update will touch is only knowable from the stored line, because the caller
     * named a cart item without saying which option it is. A partial identity counts: the option is still resolved
     * from the stored line, so it has to be replicated before the update can run.
     */
    fun needsStoredLineForReplication(token: String?, identity: CartItemUpdateIdentity): Boolean {
        return token != null && identity.productOptionToken == null
    }

    /**
     * True when every identity field the caller supplied is absent or equal to the stored line's, meaning the update
     * targets that same line and its stored customizations survive. Any difference is a variant swap, which keeps the
     * supplied identity and does not carry the stored customizations over.
     */
    fun isSameLine(requested: CartItemUpdateIdentity, stored: CartItemUpdateIdentity): Boolean {
        return (requested.productToken == null || requested.productToken == stored.productToken) &&
            (requested.productOptionToken == null || requested.productOptionToken == stored.productOptionToken) &&
            (
                requested.productCollectionToken == null ||
                    requested.productCollectionToken == stored.productCollectionToken
                ) &&
            (requested.brandToken == null || requested.brandToken == stored.brandToken)
    }
}
