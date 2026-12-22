package com.faire.catalogs.test.brands

import com.faire.brands.BrandEvent
import com.faire.catalogs.test.users.AbstractUserTester
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.session.SessionData
import com.faire.localization.LocaleKey
import com.faire.proto.data.BasicUser
import com.faire.proto.data.Image
import com.faire.proto.data.Retailer
import com.faire.proto.data.User
import com.faire.proto.data.UserRole
import com.google.inject.assistedinject.Assisted
import com.google.inject.assistedinject.AssistedInject
import javax.annotation.Nullable

class BrandUserTester @AssistedInject private constructor(
    private val tokenGenerator: StatefulFakeTokenGenerator,
    val wireAdapter: WireAdapter,
    @Assisted val brand: BrandEvent,
    @Assisted localeKey: LocaleKey,
    @Nullable @Assisted userSessionData: SessionData?,
) : AbstractUserTester() {
    private var userSessionData: SessionData? = null

    init {
        this.localeKey = localeKey
        this.userSessionData = userSessionData
    }

    override val basicUser = BasicUser(
        type = User.Type.BRAND_USER,
        token = brand.ownerUserToken!!.id,
        firstName = "Brandy",
        lastName = "",
        localeKey = localeKey.toProto(),
        emailAddress = brand.ownerUserToken!!.id + "+branduser@faire.com",
        active = true,
        blacklisted = false,
        isEmployee = false,
        retailerToken = null,
        brandToken = brand.token.id,
        roles = listOf(UserRole.MAKER),
        profileImage = Image(
            token = tokenGenerator.generateToken<IMAGE>(TokenType.IMAGE).id,
            url = "https://cdn.faire.com/fastly/profile_image_${brand.ownerUserToken}.png",
        ),
        createdAt = brand.createdAt.millis,
        updatedAt = brand.createdAt.millis,
    )

    override fun setSessionData(): SessionData {
        return if (userSessionData != null) {
            sessionDataProvider.set(userSessionData!!)
        } else {
            super.setSessionData()
        }
    }

    fun getOwnerToken(): Token<USER> {
        return basicUser.token!!.toToken()
    }

    val brandToken: String = basicUser.brandToken ?: ""

    fun getBrandToken(): Token<BRAND> = brandToken.toToken()

    /**
     * Note catalogs doesn't track retailers now (but if that changes please update this comment).
     *
     * This is just a convenience method for tests.
     */
    fun createFakeRetailer(
        name: String,
        email: String? = null,
    ): Retailer {
        val token = tokenGenerator.generateToken<RETAILER>(RETAILER)
        return Retailer(
            token = token.id,
            name = name,
            emailAddress = email ?: "$token@example.com",
        )
    }

    interface Factory {
        fun signUp(
            brand: BrandEvent,
            localeKey: LocaleKey = LocaleKey.ENGLISH,
            @Nullable userSessionData: SessionData? = null,
        ): BrandUserTester
    }
}
