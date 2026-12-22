package com.faire.shop_integration.faire.brand

import com.faire.core.session.SessionData
import com.faire.proto.data.UserRole
import com.faire.shop_integration.authentication.SessionLinkScoper
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandSessionLinkScoper @Inject constructor(
    private val brandLinkScoping: BrandLinkScoping,
) : SessionLinkScoper {
    override val userRole = UserRole.MAKER

    override fun matches(session: SessionData): Boolean = session.isBrand

    override fun inLinkScope(session: SessionData, code: () -> Any): Any =
        brandLinkScoping.inFaireBrandScope(session.brandToken!!, false, code)
}
