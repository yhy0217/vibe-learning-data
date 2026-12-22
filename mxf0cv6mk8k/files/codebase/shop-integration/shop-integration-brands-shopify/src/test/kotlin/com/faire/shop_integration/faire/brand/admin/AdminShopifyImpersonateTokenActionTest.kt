package com.faire.shop_integration.faire.brand.admin

import com.faire.api.isInstanceOf
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.web.exception.EmptyResponseException
import com.faire.shop_integration.ShopifyImpersonateTokenRequest
import com.faire.shop_integration.ShopifyImpersonateTokenRequest.Action.ACTION_UNKNOWN
import com.faire.shop_integration.ShopifyImpersonateTokenRequest.Action.END
import com.faire.shop_integration.ShopifyImpersonateTokenRequest.Action.MINT
import com.faire.writemode.WriteMode.WRITE_MODE_RW
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val MINTED_TOKEN = "minted-impersonation-token"
private const val MINTED_SESSION_ID = "minted-session-id"
private const val PRESENTED_TOKEN = "presented-impersonation-token"
private const val EXPIRES_AT_MILLIS = 1_700_000_060_000L

@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class AdminShopifyImpersonateTokenActionTest {
    private val impersonationService = mockk<ShopifyImpersonationService>()
    private val action = AdminShopifyImpersonateTokenAction(impersonationService)
    private val brandToken: Token<BRAND> = Token.generate()
    private val posLinkId: String = Token.generate<RETAILER_POS_LINK>().id

    @Test
    fun `a request is delegated with its shape and the minted result mapped onto the response`() {
        var delegated: ShopifyImpersonationService.SessionRequest? = null
        every { impersonationService.execute(any()) } answers {
            delegated = firstArg()
            mintedSession()
        }

        val response = action.handle(
            brandToken,
            ShopifyImpersonateTokenRequest(
                action = MINT,
                token = PRESENTED_TOKEN,
                writeMode = WRITE_MODE_RW,
                posLinkId = posLinkId,
            ),
        )

        with(delegated!!) {
            assertThat(this.action).isEqualTo(MINT)
            assertThat(this.brandToken).isEqualTo(this@AdminShopifyImpersonateTokenActionTest.brandToken)
            assertThat(presentedToken).isEqualTo(PRESENTED_TOKEN)
            assertThat(requestedWriteMode).isEqualTo(WRITE_MODE_RW)
            assertThat(requestedPosLinkId).isEqualTo(posLinkId)
        }
        with(response) {
            assertThat(token).isEqualTo(MINTED_TOKEN)
            assertThat(writeMode).isEqualTo(WRITE_MODE_RW)
            assertThat(sid).isEqualTo(MINTED_SESSION_ID)
            assertThat(expiresAtMillis).isEqualTo(EXPIRES_AT_MILLIS)
        }
    }

    @Test
    fun `a start carries no presented token, requested mode or store through to the service`() {
        var delegated: ShopifyImpersonationService.SessionRequest? = null
        every { impersonationService.execute(any()) } answers {
            delegated = firstArg()
            mintedSession()
        }

        action.handle(brandToken, ShopifyImpersonateTokenRequest(action = MINT))

        with(delegated!!) {
            assertThat(presentedToken).isNull()
            assertThat(requestedWriteMode).isNull()
            assertThat(requestedPosLinkId).isNull()
        }
    }

    /**
     * The action does not decide which actions are supported: rejecting an unrecognised one before the service has
     * authorized the caller is what turned a forbidden request into a bad one, so the action hands it down untouched.
     */
    @Test
    fun `an unrecognised action is handed to the service rather than rejected by the action`() {
        var delegated: ShopifyImpersonationService.SessionRequest? = null
        every { impersonationService.execute(any()) } answers {
            delegated = firstArg()
            mintedSession()
        }

        action.handle(brandToken, ShopifyImpersonateTokenRequest(action = ACTION_UNKNOWN))

        assertThat(delegated!!.action).isEqualTo(ACTION_UNKNOWN)
    }

    @Test
    fun `an ended session is mapped onto the empty 204 response`() {
        var delegated: ShopifyImpersonationService.SessionRequest? = null
        every { impersonationService.execute(any()) } answers {
            delegated = firstArg()
            ShopifyImpersonationService.SessionEnded
        }

        assertThatThrownBy {
            action.handle(brandToken, ShopifyImpersonateTokenRequest(action = END, token = PRESENTED_TOKEN))
        }.isInstanceOf<EmptyResponseException>()

        with(delegated!!) {
            assertThat(this.action).isEqualTo(END)
            assertThat(presentedToken).isEqualTo(PRESENTED_TOKEN)
        }
    }

    private fun mintedSession(): ShopifyImpersonationService.MintedSession {
        return ShopifyImpersonationService.MintedSession(
            token = MINTED_TOKEN,
            writeMode = WRITE_MODE_RW,
            sid = MINTED_SESSION_ID,
            expiresAtMillis = EXPIRES_AT_MILLIS,
        )
    }
}
