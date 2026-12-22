package com.faire.layout.stores_like_yours

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.layout.LayoutServiceSetting
import com.faire.layout.LayoutServiceSetting.STORES_LIKE_YOURS_XP_261126
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.layout.StoresLikeYoursArm
import com.faire.settings.FakeSettings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class StoresLikeYoursModuleDataTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val sessionData = FakeRetailerSessionData(retailerToken = retailerToken)
    private val settings = FakeSettings.create(definitions = setOf(LayoutServiceSetting))

    private val products = listOf("p_one".toToken<PRODUCT>(), "p_two".toToken<PRODUCT>())
    private val signals = StoresLikeYoursSignals(storeType = "gift shops", chips = listOf("Premium", "Local"))
    private val retailer = LayoutRetailer(token = retailerToken.id)
    private val bannerProductsFetcher = mockk<StoresLikeYoursBannerProductsFetcher> {
        every { products(retailerToken, retailer) } returns products.asModuleResult()
    }
    private val signalsFetcher = mockk<StoresLikeYoursSignalsFetcher> {
        every { signals(retailerToken) } returns StoresLikeYoursModuleResult.Available(signals)
    }

    private val moduleData = StoresLikeYoursModuleData(
        bannerProductsFetcher = bannerProductsFetcher,
        signalsFetcher = signalsFetcher,
        settings = settings,
    )

    @Test
    fun `serves nothing and reads no source for the unknown arm`() {
        settings.writeSingleValue(STORES_LIKE_YOURS_XP_261126, StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_UNKNOWN)

        assertThat(moduleData.banner(sessionData, retailer)).isNull()
        verify(exactly = 0) { bannerProductsFetcher.products(any(), any()) }
        verify(exactly = 0) { signalsFetcher.signals(any()) }
    }

    @Test
    fun `serves the products without signals for the control arm`() {
        settings.writeSingleValue(STORES_LIKE_YOURS_XP_261126, StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_CONTROL)

        assertThat(moduleData.banner(sessionData, retailer)).isEqualTo(
            StoresLikeYoursBanner(
                arm = StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_CONTROL,
                products = products,
                signals = null,
            ),
        )
        verify(exactly = 0) { signalsFetcher.signals(any()) }
    }

    @Test
    fun `serves nothing for the control arm when the retailer has no banner products`() {
        settings.writeSingleValue(STORES_LIKE_YOURS_XP_261126, StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_CONTROL)
        every { bannerProductsFetcher.products(retailerToken, retailer) } returns StoresLikeYoursModuleResult.Hidden

        assertThat(moduleData.banner(sessionData, retailer)).isNull()
    }

    @ParameterizedTest
    @EnumSource(
        StoresLikeYoursArm::class,
        names = ["STORES_LIKE_YOURS_ARM_UNKNOWN", "STORES_LIKE_YOURS_ARM_CONTROL"],
    )
    fun `is not in treatment for the control and unknown arms`(arm: StoresLikeYoursArm) {
        settings.writeSingleValue(STORES_LIKE_YOURS_XP_261126, arm)

        assertThat(moduleData.isInTreatment(sessionData)).isFalse()
    }

    @ParameterizedTest
    @EnumSource(
        StoresLikeYoursArm::class,
        names = ["STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS", "STORES_LIKE_YOURS_ARM_MATCHED_COPY"],
    )
    fun `is in treatment for each treatment arm`(arm: StoresLikeYoursArm) {
        settings.writeSingleValue(STORES_LIKE_YOURS_XP_261126, arm)

        assertThat(moduleData.isInTreatment(sessionData)).isTrue()
    }

    @ParameterizedTest
    @EnumSource(
        StoresLikeYoursArm::class,
        names = ["STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS", "STORES_LIKE_YOURS_ARM_MATCHED_COPY"],
    )
    fun `serves the products and signals for each treatment arm`(arm: StoresLikeYoursArm) {
        settings.writeSingleValue(STORES_LIKE_YOURS_XP_261126, arm)

        assertThat(moduleData.banner(sessionData, retailer))
            .isEqualTo(StoresLikeYoursBanner(arm = arm, products = products, signals = signals))
    }

    @Test
    fun `serves nothing when the retailer has no banner products`() {
        settings.writeSingleValue(STORES_LIKE_YOURS_XP_261126, StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS)
        every { bannerProductsFetcher.products(retailerToken, retailer) } returns StoresLikeYoursModuleResult.Hidden

        assertThat(moduleData.banner(sessionData, retailer)).isNull()
    }

    @Test
    fun `still serves the products when there are no signals`() {
        settings.writeSingleValue(STORES_LIKE_YOURS_XP_261126, StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS)
        every { signalsFetcher.signals(retailerToken) } returns StoresLikeYoursModuleResult.Hidden

        val banner = moduleData.banner(sessionData, retailer)!!

        assertThat(banner.signals).isNull()
        assertThat(banner.products).isEqualTo(products)
    }

    @Test
    fun `propagates source errors instead of hiding the banner`() {
        settings.writeSingleValue(STORES_LIKE_YOURS_XP_261126, StoresLikeYoursArm.STORES_LIKE_YOURS_ARM_SIGNAL_CHIPS)
        every { bannerProductsFetcher.products(retailerToken, retailer) } throws IllegalStateException("dynamo down")

        assertThatThrownBy { moduleData.banner(sessionData, retailer) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessage("dynamo down")
    }
}
