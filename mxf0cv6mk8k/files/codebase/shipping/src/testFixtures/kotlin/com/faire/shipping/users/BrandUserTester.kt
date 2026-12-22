package com.faire.shipping.users

import com.faire.brands.ShippingBrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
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
import com.faire.proto.data.BasicUser
import com.faire.proto.data.Image
import com.faire.proto.data.User
import com.faire.proto.data.UserRole
import com.google.inject.Injector
import com.google.inject.Provider
import com.google.inject.assistedinject.Assisted
import com.google.inject.assistedinject.AssistedInject
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScope

/**
 * A BrandUserTester for the shipping service, used to create and manage brand user sessions in tests.
 *
 * This class provides all the properties necessary to create a BasicUser for shipping tests.
 */
class BrandUserTester @AssistedInject private constructor(
    override val actionScope: ActionScope,
    override val sessionDataProvider: TestSessionDataProvider,
    override val requestInformationProvider: TestActionScopedRequestInformationProvider,
    override val interceptorChainEmulator: InterceptorChainEmulator,
    override val webActionResponseMarshaller: WebActionResponseMarshaller,
    override val injectorProvider: Provider<Injector>,
    @Assisted val basicUser: BasicUser,
    @Assisted val brand: ShippingBrandEvent,
) : BaseUserTester() {

    init {
        localeKey = LocaleKey.fromProto(basicUser.localeKey!!)
    }

    override val userToken: Token<USER> get() = basicUser.token!!.toToken()

    override fun setSessionData(): SessionData {
        return sessionDataProvider.set(
            user = basicUser,
            isEmployeeImpersonating = basicUser.isEmployee == true,
        )
    }

    fun getBrandToken(): Token<BRAND> = brand.token

    /**
     * Sets up the user session for this brand user.
     * This should be called before making authenticated requests.
     */
    fun setUpSession() {
        setSessionData()
    }

    internal interface AssistedFactory {
        fun create(basicUser: BasicUser, brand: ShippingBrandEvent): BrandUserTester
    }

    /**
     * Factory for creating [BrandUserTester]s.
     */
    @Singleton
    class Factory @Inject internal constructor(
        private val assistedFactory: AssistedFactory,
        private val clock: Clock,
        private val brandBuilderProvider: Provider<BrandBuilder>,
    ) {
        /**
         * Creates a BrandUserTester for an existing brand token.
         */
        fun create(
            brandEvent: ShippingBrandEvent? = null,
            localeKey: LocaleKey = LocaleKey.ENGLISH,
        ): BrandUserTester {
            val brand = brandEvent ?: brandBuilderProvider.get().build()
            val basicUser = createBasicUser(brand, localeKey)
            return assistedFactory.create(basicUser, brand)
        }

        private fun createBasicUser(brandEvent: ShippingBrandEvent, localeKey: LocaleKey): BasicUser {
            val ownerUserToken = Token.generate<USER>()
            return BasicUser(
                type = User.Type.BRAND_USER,
                token = ownerUserToken.id,
                firstName = "Brand",
                lastName = "Owner",
                localeKey = localeKey.toProto(),
                emailAddress = "${ownerUserToken.id}+brandowner@faire.com",
                active = true,
                blacklisted = false,
                isEmployee = false,
                retailerToken = null,
                brandToken = brandEvent.token.id,
                roles = listOf(UserRole.MAKER),
                profileImage = Image(
                    token = Token.generate<IMAGE>().id,
                    url = "https://cdn.faire.com/fastly/profile_image_$ownerUserToken.png",
                ),
                createdAt = clock.currentTimeMillis(),
                updatedAt = clock.currentTimeMillis(),
            )
        }
    }
}
