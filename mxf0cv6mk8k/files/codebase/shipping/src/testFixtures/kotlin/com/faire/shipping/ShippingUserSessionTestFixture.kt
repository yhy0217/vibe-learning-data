package com.faire.shipping

import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.session.TestSessionDataProvider
import com.faire.localization.LocaleKey
import com.faire.proto.data.BasicUser
import com.faire.proto.data.Image
import com.faire.proto.data.User
import com.faire.proto.data.UserRole
import jakarta.inject.Inject

class ShippingUserSessionTestFixture @Inject internal constructor(
    private val sessionDataProvider: TestSessionDataProvider,
    private val capabilitiesClient: FakeCapabilitiesClient,
) {

    /**
     * Sets up a brand user session for testing.
     * Creates a MAKER user associated with the provided brand token.
     */
    fun setUpBrandUserSession(
        brandToken: Token<BRAND>,
    ): Token<USER> {
        val userToken = Token.generate<USER>()
        sessionDataProvider.set(
            user = BasicUser(
                type = User.Type.BRAND_USER,
                token = userToken.id,
                brandToken = brandToken.id,
                firstName = "Brand",
                lastName = "Owner",
                emailAddress = "brandowner@faire.com",
                localeKey = LocaleKey.ENGLISH.toProto(),
                active = true,
                blacklisted = false,
                isEmployee = false,
                roles = listOf(UserRole.MAKER),
                profileImage = Image(
                    token = Token.generate<IMAGE>().id,
                    url = "https://cdn.faire.com/profile.png",
                ),
            ),
        )
        return userToken
    }

    /**
     * Sets up a retailer user session for testing.
     * Creates a user associated with the provided retailer token.
     */
    fun setUpRetailerUserSession(retailerToken: Token<RETAILER>): Token<USER> {
        val userToken = Token.generate<USER>()
        sessionDataProvider.set(
            user = BasicUser(
                type = User.Type.USER,
                token = userToken.id,
                retailerToken = retailerToken.id,
                firstName = "Retailer",
                lastName = "Owner",
                emailAddress = "retailer@faire.com",
                localeKey = LocaleKey.ENGLISH.toProto(),
                active = true,
                blacklisted = false,
                isEmployee = false,
                roles = listOf(UserRole.RETAILER),
                profileImage = Image(
                    token = Token.generate<IMAGE>().id,
                    url = "https://cdn.faire.com/profile.png",
                ),
            ),
        )
        return userToken
    }

    /**
     * Sets up an employee user session for testing.
     * Creates an ADMIN user with DEFAULT_EMPLOYEE capability and any additional capabilities specified.
     */
    fun setUpEmployeeUserSession(
        additionalCapabilities: Set<CapabilityEnum> = setOf(),
    ): Token<USER> {
        val userToken = Token.generate<USER>()
        sessionDataProvider.set(
            user = BasicUser(
                type = User.Type.ADMIN,
                token = userToken.id,
                firstName = "Employee",
                lastName = "User",
                emailAddress = "employee@faire.com",
                localeKey = LocaleKey.ENGLISH.toProto(),
                active = true,
                blacklisted = false,
                isEmployee = true,
                roles = listOf(UserRole.ADMIN),
                profileImage = Image(
                    token = Token.generate<IMAGE>().id,
                    url = "https://cdn.faire.com/profile.png",
                ),
            ),
        )

        val employeeCapabilities = mutableSetOf(CapabilityEnum.DEFAULT_EMPLOYEE)
        employeeCapabilities.addAll(additionalCapabilities)
        capabilitiesClient.setUserCapabilities(userToken, employeeCapabilities)
        return userToken
    }
}
