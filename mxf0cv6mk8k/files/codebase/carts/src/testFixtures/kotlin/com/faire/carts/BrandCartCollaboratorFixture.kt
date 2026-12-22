package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.USER
import com.faire.proto.data.Image

internal object BrandCartCollaboratorFixture {
    fun create(
        brandToken: Token<BRAND> = Token.generate(),
        brandCartToken: Token<BRAND_CART> = Token.generate(),
        collaboratorUserToken: Token<USER> = Token.generate(),
        placedOrderUserToken: Token<USER>? = null,
        collaboratorName: String = "Test User",
        collaboratorFirstName: String = "Test",
        profileImage: Image? = null,
    ): BrandCartCollaborator {
        return BrandCartCollaborator().apply {
            this.brandToken = brandToken
            this.brandCartToken = brandCartToken
            this.collaboratorUserToken = collaboratorUserToken
            this.placedOrderUserToken = placedOrderUserToken
            this.collaboratorName = collaboratorName
            this.collaboratorFirstName = collaboratorFirstName
            this.profileImage = profileImage
        }
    }
}
