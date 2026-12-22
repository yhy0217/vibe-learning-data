package com.faire.shop_integration.faire.brand.widget

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_WIDGET)
internal class UpdateShopifyWidgetAppProxyEnablementActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<TokenType.BRAND>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken
    }

    @Test
    fun `should create new setting when enabling app proxy for first time`() {
        val response = brandsPosTester.updateShopifyWidgetAppProxyEnablement(enabled = true)

        assertThat(response.isSuccess).isTrue()

        transactor.callReplicaReadOnly { session ->
            val dbSetting = findWidgetSetting(session)
            assertThat(dbSetting).isNotNull()
            assertThat(dbSetting!!.appProxyEnabled).isTrue()
        }
    }

    @Test
    fun `should create new setting when disabling app proxy for first time`() {
        val response = brandsPosTester.updateShopifyWidgetAppProxyEnablement(enabled = false)

        assertThat(response.isSuccess).isTrue()

        transactor.callReplicaReadOnly { session ->
            val dbSetting = findWidgetSetting(session)
            assertThat(dbSetting).isNotNull()
            assertThat(dbSetting!!.appProxyEnabled).isFalse()
        }
    }

    @Test
    fun `should update existing setting when changing app proxy preference`() {
        // First, create a setting with app proxy enabled
        brandsPosTester.updateShopifyWidgetAppProxyEnablement(enabled = true)

        val initialSettingToken = transactor.callReplicaReadOnly { session ->
            val initialSetting = findWidgetSetting(session)
            assertThat(initialSetting!!.appProxyEnabled).isTrue()
            initialSetting.brandLinkToken
        }

        // Now disable it
        val response = brandsPosTester.updateShopifyWidgetAppProxyEnablement(enabled = false)

        assertThat(response.isSuccess).isTrue()

        transactor.callReplicaReadOnly { session ->
            val updatedSetting = findWidgetSetting(session)
            assertThat(updatedSetting).isNotNull()
            assertThat(updatedSetting!!.appProxyEnabled).isFalse()
            assertThat(updatedSetting.brandLinkToken).isEqualTo(initialSettingToken)
        }
    }

    @Test
    fun `should handle null enabled value by defaulting to false`() {
        val response = brandsPosTester.updateShopifyWidgetAppProxyEnablement(enabled = null)

        assertThat(response.isSuccess).isTrue()

        transactor.callReplicaReadOnly { session ->
            val dbSetting = findWidgetSetting(session)
            assertThat(dbSetting).isNotNull()
            assertThat(dbSetting!!.appProxyEnabled).isFalse()
        }
    }

    private fun findWidgetSetting(session: ReadSession): DbFaireDirectShopifyWidgetSetting? {
        val brandLink = brandsPosTester.brandLinkToken!!
        return FaireDirectShopifyWidgetSettingQueries.singleOrNullByBrandLinkToken(
            session = session,
            brandLinkToken = brandLink,
        )
    }
}
