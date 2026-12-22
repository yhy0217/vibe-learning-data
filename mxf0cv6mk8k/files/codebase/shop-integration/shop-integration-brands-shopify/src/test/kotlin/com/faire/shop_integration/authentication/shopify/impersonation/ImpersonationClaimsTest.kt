package com.faire.shop_integration.authentication.shopify.impersonation

import com.faire.api.isInstanceOf
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.writemode.WriteMode
import io.jsonwebtoken.Jwts
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.util.Date

@TagProductArea(ProductArea.FAIRESYNC)
internal class ImpersonationClaimsTest {
    @Test
    fun `round trip serialization is lossless and expiration is 60 seconds`() {
        val issuedAt = Date(1_700_000_000_000L)
        val original = ImpersonationClaims.create(
            dest = Token.generate<BRAND>().id,
            sub = Token.generate<USER>().id,
            aud = "shopify-app-client-id",
            sid = "session-id",
            jti = "jwt-id",
            issuedAt = issuedAt,
            writeMode = WriteMode.WRITE_MODE_RO,
        )

        val roundTripped = ImpersonationClaims.fromPayload(
            Jwts.claims().add(original.toPayload()).build(),
        )

        assertThat(roundTripped).isEqualTo(original)
        assertThat((roundTripped.exp.time - roundTripped.iat.time) / 1000).isEqualTo(60L)
    }

    @Test
    fun `mutating caller issuedAt after create does not change claim timestamps`() {
        val issuedAt = Date(1_700_000_000_000L)
        val claims = ImpersonationClaims.create(
            dest = Token.generate<BRAND>().id,
            sub = Token.generate<USER>().id,
            aud = "shopify-app-client-id",
            sid = "session-id",
            jti = "jwt-id",
            issuedAt = issuedAt,
            writeMode = WriteMode.WRITE_MODE_RO,
        )

        issuedAt.time = 1_800_000_000_000L

        assertThat(claims.iat.time).isEqualTo(1_700_000_000_000L)
        assertThat((claims.exp.time - claims.iat.time) / 1000).isEqualTo(60L)
    }

    @Test
    fun `pos link id round trips when present and is absent from the payload when not`() {
        val withStore = ImpersonationClaims.create(
            dest = Token.generate<BRAND>().id,
            sub = Token.generate<USER>().id,
            aud = "shopify-app-client-id",
            sid = "session-id",
            jti = "jwt-id",
            issuedAt = Date(1_700_000_000_000L),
            writeMode = WriteMode.WRITE_MODE_RO,
            posLinkId = "pos-link-id",
        )

        assertThat(withStore.toPayload()).containsEntry(ImpersonationClaims.POS_LINK_ID_CLAIM, "pos-link-id")
        assertThat(ImpersonationClaims.fromPayload(Jwts.claims().add(withStore.toPayload()).build()))
            .isEqualTo(withStore)
        assertThat(validPayload()).doesNotContainKey(ImpersonationClaims.POS_LINK_ID_CLAIM)
    }

    @Test
    fun `a token minted without a pos link id still parses`() {
        val parsed = ImpersonationClaims.fromPayload(Jwts.claims().add(validPayload()).build())

        assertThat(parsed.posLinkId).isNull()
    }

    @Test
    fun `missing sid throws typed error`() {
        val payload = validPayload().toMutableMap().apply { remove(ImpersonationClaims.SID_CLAIM) }

        assertThatThrownBy { ImpersonationClaims.fromPayload(Jwts.claims().add(payload).build()) }
            .isInstanceOf<ImpersonationClaimsParseException>()
            .hasMessage("Missing impersonation claim: sid")
    }

    @Test
    fun `missing write_mode throws typed error`() {
        val payload = validPayload().toMutableMap().apply { remove(ImpersonationClaims.WRITE_MODE_CLAIM) }

        assertThatThrownBy { ImpersonationClaims.fromPayload(Jwts.claims().add(payload).build()) }
            .isInstanceOf<ImpersonationClaimsParseException>()
            .hasMessage("Missing impersonation claim: write_mode")
    }

    @Test
    fun `unrecognized write_mode throws typed error`() {
        val payload = validPayload().toMutableMap()
            .apply { put(ImpersonationClaims.WRITE_MODE_CLAIM, "WRITE_MODE_SUPERUSER") }

        assertThatThrownBy { ImpersonationClaims.fromPayload(Jwts.claims().add(payload).build()) }
            .isInstanceOf<ImpersonationClaimsParseException>()
            .hasMessage("Invalid impersonation claim: write_mode")
    }

    @Test
    fun `issuer from another party is rejected`() {
        val payload = validPayload().toMutableMap()
            .apply { put(ImpersonationClaims.ISS_CLAIM, "https://attacker.example.com") }

        assertThatThrownBy { ImpersonationClaims.fromPayload(Jwts.claims().add(payload).build()) }
            .isInstanceOf<ImpersonationClaimsParseException>()
            .hasMessage("Invalid impersonation claim: iss")
    }

    @Test
    fun `expiration window longer than 60 seconds is rejected`() {
        val issuedAt = Date(1_700_000_000_000L)
        val payload = validPayload().toMutableMap().apply {
            put(ImpersonationClaims.IAT_CLAIM, issuedAt)
            put(ImpersonationClaims.EXP_CLAIM, Date(issuedAt.time + 120_000L))
        }

        assertThatThrownBy { ImpersonationClaims.fromPayload(Jwts.claims().add(payload).build()) }
            .isInstanceOf<ImpersonationClaimsParseException>()
            .hasMessage("Impersonation token expiration is too long: 120")
    }

    private fun validPayload(): Map<String, Any> {
        return ImpersonationClaims.create(
            dest = Token.generate<BRAND>().id,
            sub = Token.generate<USER>().id,
            aud = "shopify-app-client-id",
            sid = "session-id",
            jti = "jwt-id",
            issuedAt = Date(1_700_000_000_000L),
            writeMode = WriteMode.WRITE_MODE_RW,
        ).toPayload()
    }
}
