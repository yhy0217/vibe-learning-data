package com.faire.shipping.shipping_profile.endpoint.ddp

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.TestSessionDataProvider
import com.faire.proto.data.BasicUser
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.proto.UpdateBrandDdpWhitelistRequest
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class BrandDdpWhitelistAdminActionTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestShippingAppModule())
        }
    }

    @Inject
    private lateinit var brandDdpWhitelistAdminAction: BrandDdpWhitelistAdminAction

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    fun `admin can set and read brand DDP whitelist flag`() {
        sessionDataProvider.set(BasicUser(isEmployee = true))
        val brandToken = Token.generate<BRAND>()

        val initial = actionScopedRequestInformationProvider.enteringActionScope {
            brandDdpWhitelistAdminAction.getBrandDdpWhitelist(brandToken)
        }
        assertThat(initial.ddpWhitelisted).isFalse()

        actionScopedRequestInformationProvider.enteringActionScope {
            brandDdpWhitelistAdminAction.updateBrandDdpWhitelist(
                UpdateBrandDdpWhitelistRequest(brandToken = brandToken.id, ddpWhitelisted = true),
            )
        }

        val afterUpdate = actionScopedRequestInformationProvider.enteringActionScope {
            brandDdpWhitelistAdminAction.getBrandDdpWhitelist(brandToken)
        }
        assertThat(afterUpdate.ddpWhitelisted).isTrue()

        actionScopedRequestInformationProvider.enteringActionScope {
            brandDdpWhitelistAdminAction.updateBrandDdpWhitelist(
                UpdateBrandDdpWhitelistRequest(brandToken = brandToken.id, ddpWhitelisted = false),
            )
        }

        val afterRevert = actionScopedRequestInformationProvider.enteringActionScope {
            brandDdpWhitelistAdminAction.getBrandDdpWhitelist(brandToken)
        }
        assertThat(afterRevert.ddpWhitelisted).isFalse()
    }
}
