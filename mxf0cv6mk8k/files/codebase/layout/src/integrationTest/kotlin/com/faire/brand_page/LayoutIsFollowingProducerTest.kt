package com.faire.brand_page

import com.faire.brand.header.IsFollowingProducer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.time.Clock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.users.BrandUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.retailers.RetailerBrandFollowEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class LayoutIsFollowingProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var producer: IsFollowingProducer

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Test
    fun `returns true when the session retailer follows the brand`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brandToken = Token.generate<BRAND>()
        publishFollow(retailerUser.token, brandToken, version = 0L, deleted = false)

        assertThat(isFollowingAs(retailerUser, brandToken)).isTrue()
    }

    @Test
    fun `returns false when the session retailer unfollowed the brand`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brandToken = Token.generate<BRAND>()
        publishFollow(retailerUser.token, brandToken, version = 0L, deleted = false)
        publishFollow(retailerUser.token, brandToken, version = 1L, deleted = true)

        assertThat(isFollowingAs(retailerUser, brandToken)).isFalse()
    }

    @Test
    fun `returns false when only a different retailer follows the brand`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brandToken = Token.generate<BRAND>()
        publishFollow(Token.generate(), brandToken, version = 0L, deleted = false)

        assertThat(isFollowingAs(retailerUser, brandToken)).isFalse()
    }

    @Test
    fun `returns false when the session retailer never followed the brand`() {
        val retailerUser = retailerUserTesterFactory.create()

        assertThat(isFollowingAs(retailerUser, Token.generate())).isFalse()
    }

    @Test
    fun `returns false for a brand user`() {
        val brandToken = Token.generate<BRAND>()
        val brandUser = brandUserTesterFactory.create(brandToken = brandToken)
        brandUser.localeKey = LocaleKey.ENGLISH

        val result = brandUser.inSession { producer.produce(sessionDataProvider.getOrThrow(), brandToken) }

        assertThat(result).isFalse()
    }

    private fun isFollowingAs(retailerUser: RetailerUserTester, brandToken: Token<BRAND>): Boolean {
        retailerUser.localeKey = LocaleKey.ENGLISH
        return retailerUser.inSession { producer.produce(sessionDataProvider.getOrThrow(), brandToken) }
    }

    private fun publishFollow(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        version: Long,
        deleted: Boolean,
    ) {
        eventBus.simulatePublish(
            RetailerBrandFollowEvent(
                version = version,
                retailerToken = retailerToken,
                brandToken = brandToken,
                deleted = deleted,
                updatedAt = clock.currentDateTime(),
            ),
        )
    }
}
