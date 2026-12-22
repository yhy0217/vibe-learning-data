package com.faire.catalogs.test.users

import com.faire.brand.createAdminUser
import com.faire.brands.BrandEvent
import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.USER
import com.faire.core.event.ServiceEventFixture
import com.faire.core.session.SessionData
import com.faire.core.session.toSessionsProto
import com.faire.localization.LocaleKey
import com.faire.proto.data.BasicUser
import com.faire.proto.data.User
import com.faire.proto.data.UserRole
import com.faire.session.SessionsClient
import com.faire.session.UpsertUserSessionDataRequest
import com.faire.session.UserSessionData
import com.google.inject.assistedinject.Assisted
import com.google.inject.assistedinject.AssistedInject
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.NetworkInterceptor
import java.util.Optional
import kotlin.jvm.optionals.getOrElse
import kotlin.jvm.optionals.getOrNull

class AdminUserTester @AssistedInject private constructor(
    tokenGenerator: StatefulFakeTokenGenerator,
    val brandUserTesterFactory: BrandUserTester.Factory,
    private val sessionsClient: SessionsClient,
    allNetworkInterceptorFactories: List<NetworkInterceptor.Factory>,
    @Assisted localeKey: LocaleKey,
    @Assisted additionalRoles: Set<UserRole>,
    @Assisted userToken: Optional<Token<USER>>,
) : AbstractUserTester() {
    override val networkInterceptorFactories = allNetworkInterceptorFactories.filter {
        it::class.qualifiedName!!.contains("UserSessionAuthorizationInterceptor")
    }

    private var impersonatingOrEditingAsBrandSessionData: SessionData? = null

    override val basicUser = BasicUser(
        token = userToken.getOrNull()?.id ?: tokenGenerator.generateToken<USER>(TokenType.USER).id,
        type = User.Type.ADMIN,
        roles = (additionalRoles + UserRole.ADMIN).toList(),
        localeKey = localeKey.toProto(),
        active = true,
    )

    init {
        this.localeKey = localeKey
    }

    fun impersonate(brand: BrandEvent): BrandUserTester {
        impersonatingOrEditingAsBrandSessionData = createUserSessionDataForBrand(brand)
        return brandUserTesterFactory.signUp(
            brand = brand,
            localeKey = this.localeKey!!,
            userSessionData = impersonatingOrEditingAsBrandSessionData,
        )
    }

    fun <T> editingAsBrand(brand: BrandEvent, block: () -> T): T {
        impersonatingOrEditingAsBrandSessionData = getEditingAsBrandSessionData(brand)

        try {
            return block()
        } finally {
            sessionDataProvider.set(getNotEditingAsBrandSessionData())
        }
    }

    override fun setSessionData(): SessionData {
        return if (impersonatingOrEditingAsBrandSessionData != null) {
            sessionDataProvider.set(impersonatingOrEditingAsBrandSessionData!!)
        } else {
            super.setSessionData()
        }
    }

    internal interface AssistedFactory {
        fun create(
            localeKey: LocaleKey,
            additionalRoles: Set<UserRole>,
            userToken: Optional<Token<USER>>,
        ): AdminUserTester
    }

    private fun createUserSessionDataForBrand(brand: BrandEvent): SessionData {
        return upsertUserSessionData { currentSessionData ->
            currentSessionData.copy(
                user_token = brand.ownerUserToken?.id,
                brand_token = brand.token.id,
                impersonator_token = basicUser.token,
                roles = listOf(UserRole.MAKER),
            )
        }
    }

    private fun getEditingAsBrandSessionData(brand: BrandEvent): SessionData {
        return upsertUserSessionData { it.copy(edit_as_brand_token = brand.token.id) }
    }

    private fun getNotEditingAsBrandSessionData(): SessionData {
        return upsertUserSessionData { it.copy(edit_as_brand_token = null) }
    }

    private fun upsertUserSessionData(updateBlock: (UserSessionData) -> UserSessionData): SessionData {
        if (sessionDataProvider.get() == null) {
            setSessionData()
        }
        val sessionDataToUpdate = updateBlock(sessionDataProvider.getOrThrow().toSessionsProto())
        val updatedSessionData = sessionsClient.UpsertSession()
            .executeBlocking(UpsertUserSessionDataRequest(data_ = listOf(sessionDataToUpdate)))
            .data_
            .single()
        return SessionData.fromUserSessionData(updatedSessionData)
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val assistedFactory: AssistedFactory,
        private val serviceEventFixture: ServiceEventFixture,
        private val capabilitiesClient: FakeCapabilitiesClient,
    ) {
        fun create(
            localeKey: LocaleKey = LocaleKey.ENGLISH,
            additionalRoles: Collection<UserRole> = setOf(),
            userToken: Optional<Token<USER>> = Optional.ofNullable(null),
            capabilities: Set<CapabilityEnum> = setOf(),
        ): AdminUserTester {
            val userRoles = additionalRoles.toSet() + UserRole.ADMIN

            val actualUserToken = userToken.getOrElse {
                serviceEventFixture.createAdminUser(
                    active = true,
                    additionalRoles = userRoles,
                    localeKey = localeKey,
                ).token
            }

            if (capabilities.isNotEmpty()) {
                capabilitiesClient.setUserCapabilities(actualUserToken, capabilities)
            }

            return assistedFactory.create(
                localeKey = localeKey,
                additionalRoles = userRoles,
                userToken = Optional.of(actualUserToken),
            )
        }
    }
}
