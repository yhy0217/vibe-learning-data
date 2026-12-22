package com.faire.carts.test

import com.faire.carts.TestSetupHelper
import com.faire.carts.actions.UpdateCartV2Action
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.session.SessionData
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.misk.testers.BaseUserTester
import com.faire.misk.testers.InterceptorChainEmulator
import com.faire.misk.testers.WebActionResponseMarshaller
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.carts.UpdateCartResponseV2
import com.faire.proto.data.BasicUser
import com.faire.proto.data.Image
import com.faire.proto.data.User
import com.google.inject.Injector
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScope
import java.util.UUID

internal class AdminUserTester(
    private val factory: Factory,
    private val basicUser: BasicUser,
) : BaseUserTester() {
    override val actionScope = factory.actionScope
    override val requestInformationProvider = factory.requestScopedRequestInformationProvider
    override val sessionDataProvider = factory.sessionDataProvider
    override val interceptorChainEmulator = factory.interceptorChainEmulator
    override val webActionResponseMarshaller = factory.webActionResponseMarshaller
    override val injectorProvider = factory.injectorProvider
    override val userToken: Token<USER> get() = basicUser.token!!.toToken()

    private val updateCartAction = wrapAuthenticated(factory.updateCartV2Action)
    private var impersonatedRetailer: RetailerUserTester? = null

    fun updateCart(cartToken: Token<CART>, request: UpdateCartRequestV2): UpdateCartResponseV2 {
        return updateCartAction.apiUpdateCart(cartToken, request)
    }

    fun impersonate(retailer: RetailerUserTester) {
        impersonatedRetailer = retailer
    }

    fun unimpersonate() {
        impersonatedRetailer = null
    }

    override fun setSessionData(): SessionData {
        return if (impersonatedRetailer != null) {
            factory.sessionDataProvider.set(
                impersonatedRetailer!!.getBasicUser(),
                isEmployeeImpersonating = true,
            )
        } else {
            factory.sessionDataProvider.set(
                basicUser,
                isEmployeeImpersonating = false,
            )
        }
    }

    @Singleton
    internal class Factory @Inject constructor(
        internal val updateCartV2Action: UpdateCartV2Action,
        internal val actionScope: ActionScope,
        internal val clock: Clock,
        internal val requestScopedRequestInformationProvider: TestActionScopedRequestInformationProvider,
        internal val sessionDataProvider: TestSessionDataProvider,
        internal val interceptorChainEmulator: InterceptorChainEmulator,
        internal val webActionResponseMarshaller: WebActionResponseMarshaller,
        internal val injectorProvider: Provider<Injector>,
        private val testSetupHelper: TestSetupHelper,
    ) {
        fun create(localeKey: LocaleKey = LocaleKey.ENGLISH): AdminUserTester {
            val basicUser = BasicUser(
                type = User.Type.ADMIN,
                token = Token.generate<USER>().id,
                firstName = "Admin",
                lastName = "",
                localeKey = localeKey.toProto(),
                emailAddress = UUID.randomUUID().toString() + "+admin@faire.com",
                active = true,
                blacklisted = false,
                isEmployee = false,
                roles = listOf(),
                profileImage = Image(
                    token = Token.generate<IMAGE>().id,
                    url = "https://cdn.faire.com/fastly/profile_image.png",
                ),
                createdAt = clock.currentTimeMillis(),
                updatedAt = clock.currentTimeMillis(),
            )

            testSetupHelper.createUser(
                token = basicUser.token!!.toToken(),
                emailAddress = basicUser.emailAddress!!,
                imageToken = basicUser.profileImage!!.token!!.toToken(),
                firstName = basicUser.firstName,
                lastName = basicUser.lastName,
                validFullName = "${basicUser.firstName} ${basicUser.lastName}",
                localeKey = localeKey,
            )

            return AdminUserTester(this, basicUser)
        }
    }
}
