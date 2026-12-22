package com.faire.misk.authentication

import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.core.session.SessionToken
import com.faire.writemode.WriteMode
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.AUTH)
internal class SsoSessionDataTest {
    @Test
    fun `userToken is derived from OIDC sub claim`() {
        val data = createSessionData(sub = "okta-user-id-123")
        assertThat(data.userToken).isEqualTo(Token.of("u_okta-user-id-123", USER))
    }

    @Test
    fun `userToken sanitizes invalid characters from sub`() {
        val data = createSessionData(sub = "user@faire.com")
        assertThat(data.userToken).isEqualTo(Token.of("u_user_faire_com", USER))
    }

    @Test
    fun `userSessionToken is derived from OIDC jti claim`() {
        val data = createSessionData(jti = "unique-jti-456")
        assertThat(data.userSessionToken).isEqualTo(SessionToken("unique-jti-456"))
    }

    @Test
    fun `serviceAccountName is the email`() {
        val data = createSessionData(email = "test@faire.com")
        assertThat(data.serviceAccountName).isEqualTo("test@faire.com")
    }

    @Test
    fun `isFaireWorker returns true`() {
        val data = createSessionData()
        assertThat(data.isFaireWorker).isTrue()
    }

    @Test
    fun `writeMode is read-write`() {
        val data = createSessionData()
        assertThat(data.writeMode).isEqualTo(WriteMode.WRITE_MODE_RW)
    }

    @Test
    fun `entity tokens are null`() {
        val data = createSessionData()
        assertThat(data.brandToken).isNull()
        assertThat(data.retailerToken).isNull()
        assertThat(data.impersonatorToken).isNull()
        assertThat(data.accountUserToken).isNull()
        assertThat(data.editingAsBrandToken).isNull()
    }

    @Test
    fun `session type is USER`() {
        @Suppress("DEPRECATION")
        assertThat(createSessionData().type).isEqualTo(SessionData.SessionType.USER)
    }

    @Test
    fun `groups are preserved`() {
        val data = createSessionData(groups = setOf("group-a", "group-b"))
        assertThat(data.groups).containsExactlyInAnyOrder("group-a", "group-b")
    }

    @Test
    fun `isLoggedIn returns true`() {
        val data = createSessionData()
        assertThat(data.isLoggedIn).isTrue()
        assertThat(data.isLoggedOut).isFalse()
    }

    private fun createSessionData(
        sub: String = "test-sub",
        jti: String = "test-jti",
        groups: Set<String> = setOf("default-group"),
        email: String = "user@faire.com",
    ): SsoSessionData = SsoSessionData(sub = sub, jti = jti, groups = groups, email = email)
}
