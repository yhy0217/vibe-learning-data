package com.faire.layout.replication

import com.faire.brand.LayoutShopPreferencesFetcher
import com.faire.brand.ShopPreferencesEvent
import com.faire.brand.createShopPreferences
import com.faire.brand.updateShopPreferences
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.ShopPreferencesQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOP_SETTINGS)
internal class ShopPreferencesEventConsumerTest {
    @MiskTestModule
    private val module = TestLayoutAppModule()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var layoutShopPreferencesFetcher: LayoutShopPreferencesFetcher

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `upserting shop preferences works correctly`() {
        val brandToken = Token.generate<BRAND>()

        serviceEventFixture.createShopPreferences(
            brandToken = brandToken,
            hidePreorderableProducts = false,
        )

        transactor.callReplicaReadOnly { session ->
            val shouldHidePreorderableProducts = ShopPreferencesQueries.shouldHidePreorderableProducts(
                session = session,
                brandTokens = listOf(brandToken),
            )
            assertThat(shouldHidePreorderableProducts.getValue(brandToken)).isFalse()
        }

        assertThat(layoutShopPreferencesFetcher.get(brandToken).shouldShowVerticalImage).isFalse()
        assertThat(layoutShopPreferencesFetcher.get(brandToken).allowsSampleRequests).isFalse()

        serviceEventFixture.updateShopPreferences(
            brandToken = brandToken,
            hidePreorderableProducts = true,
            shouldShowVerticalImage = true,
        )

        transactor.callReplicaReadOnly { session ->
            val shouldHidePreorderableProducts = ShopPreferencesQueries.shouldHidePreorderableProducts(
                session = session,
                brandTokens = listOf(brandToken),
            )
            assertThat(shouldHidePreorderableProducts.getValue(brandToken)).isTrue()
        }

        assertThat(layoutShopPreferencesFetcher.get(brandToken).shouldShowVerticalImage).isTrue()
        assertThat(layoutShopPreferencesFetcher.get(brandToken).allowsSampleRequests).isFalse()

        eventBus.simulatePublish(
            ShopPreferencesEvent(
                brandToken = brandToken,
                version = 2L,
                productImageTags = null,
                hidePreorderableProducts = true,
                useCustomProductSort = false,
                allowsSampleRequests = true,
                shouldShowVerticalImage = true,
                enforcesRestrictionsOnFaireDirect = false,
            ),
        )

        assertThat(layoutShopPreferencesFetcher.get(brandToken).allowsSampleRequests).isTrue()
    }

    @Test
    fun `replicates enforces restrictions on faire direct`() {
        val enforcingBrandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()
        serviceEventFixture.createShopPreferences(brandToken = otherBrandToken)

        eventBus.simulatePublish(
            ShopPreferencesEvent(
                brandToken = enforcingBrandToken,
                version = 1L,
                productImageTags = null,
                hidePreorderableProducts = true,
                useCustomProductSort = false,
                allowsSampleRequests = false,
                shouldShowVerticalImage = false,
                enforcesRestrictionsOnFaireDirect = true,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            assertThat(
                ShopPreferencesQueries.findBrandsEnforcingRestrictionsOnFaireDirect(
                    session = session,
                    brandTokens = listOf(enforcingBrandToken, otherBrandToken),
                ),
            ).containsExactly(enforcingBrandToken)
        }
    }
}
