package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.persistence.DbFlashSale.Companion.getFlashSalesByTokens
import com.faire.layout.users.RetailerUserTester
import com.faire.orders.flash_sales.FlashSaleEvent
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.FlashSale
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FLASH_SALES)
internal class FlashSaleWireCacheTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var wireCache: WireCache

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var flashSaleEvent: FlashSaleEvent

    @BeforeEach
    fun beforeEach() {
        val brand = testSetupHelper.createBrand(name = "Test Brand")
        flashSaleEvent = testSetupHelper.createFlashSale(
            brandToken = brand.token,
            availableForSale = true,
            discountPercentage = 50L,
            startAt = clock.currentDateTime().minusDays(1),
            expireAt = clock.currentDateTime().plusDays(1),
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `WireCache updated when flash sale gets updated`() {
        val retailerUser = retailerUserTesterFactory.create()
        verifyWireCacheFlashSale(retailerUser, flashSaleEvent.token)

        flashSaleEvent = testSetupHelper.updateFlashSale(flashSaleEvent.token) { event ->
            event.copy(discountPercentage = 60L)
        }

        verifyWireCacheFlashSale(retailerUser, flashSaleEvent.token)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `WireCache updated when flash sale item changes`() {
        val retailerUser = retailerUserTesterFactory.create()
        verifyWireCacheFlashSale(retailerUser, flashSaleEvent.token)

        val initialFlashSale = wireCache.getFlashSalesByTokens(listOf(flashSaleEvent.token)).getValue(flashSaleEvent.token)
        assertThat(initialFlashSale.items).isEmpty()

        // Create a new flash sale item with updated quantity using testSetupHelper
        val productToken = "p_1".toToken<PRODUCT>()
        testSetupHelper.createFlashSaleItem(
            flashSaleToken = flashSaleEvent.token,
            brandToken = Token.generate(),
            productToken = productToken,
            productOptionToken = Token.generate(),
        )

        // Verify wire cache is updated
        jobPublisher.processJobs()
        val updatedFlashSale = wireCache.getFlashSalesByTokens(listOf(flashSaleEvent.token)).getValue(flashSaleEvent.token)
        assertThat(updatedFlashSale.items.first().productToken).isEqualTo(productToken.id)
    }

    private fun verifyWireCacheFlashSale(
        retailerUser: RetailerUserTester,
        flashSaleToken: Token<FLASH_SALE>,
    ) {
        retailerUser.inSession {
            transactor.callPrimaryReadOnly { session ->
                val wireCacheFlashSale = wireCache.getFlashSalesByTokens(listOf(flashSaleToken))[flashSaleToken]
                assertFlashSaleEventEqualToFlashSale(session, flashSaleEvent, wireCacheFlashSale!!)
            }
        }
    }

    private fun assertFlashSaleEventEqualToFlashSale(
        session: ReadSession,
        flashSaleEvent: FlashSaleEvent,
        flashSale: FlashSale,
    ) {
        assertThat(flashSale.token).isEqualTo(flashSaleEvent.token.id)
        assertThat(flashSale.brandToken).isEqualTo(flashSaleEvent.brandToken.id)
        assertThat(flashSale.availableForSale).isEqualTo(flashSaleEvent.availableForSale)
        assertThat(flashSale.sold).isEqualTo(flashSaleEvent.sold)
        assertThat(flashSale.startAt).isEqualTo(flashSaleEvent.startAt?.millis)
        assertThat(flashSale.expireAt).isEqualTo(flashSaleEvent.expireAt?.millis)
        assertThat(flashSale.discountPercentage).isEqualTo(flashSaleEvent.discountPercentage)
        assertThat(flashSale.channel).isEqualTo(flashSaleEvent.channel)
    }
}
