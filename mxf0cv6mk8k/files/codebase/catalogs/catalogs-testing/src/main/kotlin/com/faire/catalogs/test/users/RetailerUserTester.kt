package com.faire.catalogs.test.users

import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.session.SessionData
import com.faire.localization.LocaleKey
import com.faire.proto.data.BasicUser
import com.faire.proto.data.User
import com.faire.proto.data.UserRole
import com.google.inject.assistedinject.Assisted
import com.google.inject.assistedinject.AssistedInject
import java.util.Optional
import javax.annotation.Nullable
import kotlin.jvm.optionals.getOrNull

/**
 * This RetailerUserTester exists mainly to make it easier to port products tests from the backend monolith.  The
 * catalogs' service primary goal is the serve product-related CRUD operations to Brands. We may choose to extend it
 * to support different user roles in the future, though.
 *
 * The current intent is to let the backend monolith continue to serve products to Retailers, since the existing
 * ProductApi.getProduct response has a lot of information that's not available in catalogs.  If/when we want to port
 * the front end to use the catalogs GetProductAction instead (with a slimmed-down response), we may have to consider
 * replicating RetailerEvents to be able to properly serve them.
 */
class RetailerUserTester @AssistedInject private constructor(
    tokenGenerator: StatefulFakeTokenGenerator,
    @Assisted localeKey: LocaleKey,
    @Assisted userToken: Optional<Token<USER>>,
    @Assisted retailerToken: Optional<Token<RETAILER>>,
    @Nullable @Assisted userSessionData: SessionData?,
) : AbstractUserTester() {

    private var userSessionData: SessionData? = null

    init {
        this.localeKey = localeKey
        this.userSessionData = userSessionData
    }

    val retailerToken: Token<RETAILER>
        get() = basicUser.retailerToken!!.toToken()

    override val basicUser = BasicUser(
        token = userToken.getOrNull()?.id ?: tokenGenerator.generateToken<USER>(TokenType.USER).id,
        type = User.Type.USER,
        roles = listOf(UserRole.RETAILER),
        localeKey = localeKey.toProto(),
        retailerToken = retailerToken.getOrNull()?.id ?: tokenGenerator.generateToken<RETAILER>(TokenType.RETAILER).id,
        active = true,
    )

    override fun setSessionData(): SessionData {
        return if (userSessionData != null) {
            sessionDataProvider.set(userSessionData!!)
        } else {
            super.setSessionData()
        }
    }

    interface Factory {
        fun signUp(
            localeKey: LocaleKey = LocaleKey.ENGLISH,
            userToken: Optional<Token<USER>> = Optional.ofNullable(null),
            retailerToken: Optional<Token<RETAILER>> = Optional.ofNullable(null),
            @Nullable userSessionData: SessionData? = null,
        ): RetailerUserTester
    }
}
