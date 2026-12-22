package com.faire.catalogs.test.users

import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.session.SessionData
import com.faire.proto.data.BasicUser
import com.faire.proto.data.User
import com.google.inject.Provider
import jakarta.inject.Inject

/** Represents a logged-out user for catalogs tests. */
class AnonymousUserTester @Inject private constructor() : AbstractUserTester() {
    // Not used for logged-out sessions, but required by AbstractUserTester
    override val basicUser: BasicUser = BasicUser(
        token = null,
        type = User.Type.USER,
        roles = listOf(),
        active = false,
    )

    override val userToken: Token<USER> = Token.generate()

    override fun setSessionData(): SessionData {
        return sessionDataProvider.setLoggedOutUser()
    }

    class Factory @Inject internal constructor(
        private val testerProvider: Provider<AnonymousUserTester>,
    ) {
        fun create(): AnonymousUserTester = testerProvider.get()
    }
}
