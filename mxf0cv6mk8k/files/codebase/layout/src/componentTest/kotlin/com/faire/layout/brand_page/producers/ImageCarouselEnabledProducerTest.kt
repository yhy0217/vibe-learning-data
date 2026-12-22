package com.faire.layout.brand_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602
import com.faire.settings.Settings
import com.faire.test.DefaultFaireTestModule
import com.faire.test.DisableInjectorCache
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PAGE)
@DisableInjectorCache
internal class ImageCarouselEnabledProducerTest {
    private val settings = mockk<Settings>()

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultFaireTestModule())
            bind<Settings>().toInstance(settings)
        }
    }

    @Inject
    private lateinit var producer: ImageCarouselEnabledProducer

    @Test
    fun `returns true when retailer session has carousel setting on`() {
        val sessionData = mockk<RetailerSessionData> {
            every { retailerToken } returns Token.generate<RETAILER>()
        }
        every { settings.get(sessionData, MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602) } returns true

        assertThat(producer.produces(sessionData)).isTrue()
    }

    @Test
    fun `returns false when retailer session has carousel setting off`() {
        val sessionData = mockk<RetailerSessionData> {
            every { retailerToken } returns Token.generate<RETAILER>()
        }
        every { settings.get(sessionData, MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602) } returns false

        assertThat(producer.produces(sessionData)).isFalse()
    }

    @Test
    fun `returns false without consulting settings for non-retailer session`() {
        val sessionData = mockk<SessionData> {
            every { retailerToken } returns null
        }

        assertThat(producer.produces(sessionData)).isFalse()
    }
}
