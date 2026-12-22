package com.faire.catalogs.persistence

import com.faire.catalogs.persistence.replicated.entities.DbCatalogAccountUser
import com.faire.common.Token
import com.faire.common.TokenType.ACCOUNT_USER
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.users.AccountUserEvent
import com.faire.users.AccountUserStatus
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class AccountUserEventConsumerTest {

    @Test
    fun `sync populates brandToken, userToken, and status from event`() {
        val entity = DbCatalogAccountUser()
        val brandToken = Token.generate<BRAND>()
        val userToken = Token.generate<USER>()
        val event = brandEvent(brandToken = brandToken, userToken = userToken, status = AccountUserStatus.ACTIVE)

        entity.sync(event)

        assertThat(entity.token).isEqualTo(event.token)
        assertThat(entity.brandToken).isEqualTo(brandToken)
        assertThat(entity.retailerToken).isNull()
        assertThat(entity.userToken).isEqualTo(userToken)
        assertThat(entity.status).isEqualTo(AccountUserStatus.ACTIVE)
    }

    @Test
    fun `sync sets brandToken to null and retailerToken for retailer account users`() {
        val entity = DbCatalogAccountUser()
        val retailerToken = Token.generate<RETAILER>()
        val event = retailerEvent(retailerToken = retailerToken, userToken = Token.generate<USER>())

        entity.sync(event)

        assertThat(entity.brandToken).isNull()
        assertThat(entity.retailerToken).isEqualTo(retailerToken)
    }

    @Test
    fun `sync sets sourceVersion from event version`() {
        val entity = DbCatalogAccountUser()
        val event = brandEvent(brandToken = Token.generate<BRAND>(), userToken = Token.generate<USER>(), version = 42L)

        entity.sync(event)

        assertThat(entity.sourceVersion).isEqualTo(42L)
    }

    @Test
    fun `sync sets userToken to null for pending account users`() {
        val entity = DbCatalogAccountUser()
        val event = brandEvent(brandToken = Token.generate<BRAND>(), userToken = null, status = AccountUserStatus.PENDING)

        entity.sync(event)

        assertThat(entity.userToken).isNull()
        assertThat(entity.status).isEqualTo(AccountUserStatus.PENDING)
    }

    private fun brandEvent(
        brandToken: Token<BRAND>?,
        userToken: Token<USER>?,
        status: AccountUserStatus = AccountUserStatus.ACTIVE,
        version: Long = 1L,
    ): AccountUserEvent = AccountUserEvent(
        id = 1L,
        token = Token.generate<ACCOUNT_USER>(),
        userToken = userToken,
        brandToken = brandToken,
        retailerToken = null,
        version = version,
        status = status,
        createdAt = DateTime(0),
        updatedAt = DateTime(0),
    )

    private fun retailerEvent(retailerToken: Token<RETAILER>, userToken: Token<USER>?): AccountUserEvent = AccountUserEvent(
        id = 1L,
        token = Token.generate<ACCOUNT_USER>(),
        userToken = userToken,
        brandToken = null,
        retailerToken = retailerToken,
        version = 1L,
        status = AccountUserStatus.ACTIVE,
        createdAt = DateTime(0),
        updatedAt = DateTime(0),
    )
}
