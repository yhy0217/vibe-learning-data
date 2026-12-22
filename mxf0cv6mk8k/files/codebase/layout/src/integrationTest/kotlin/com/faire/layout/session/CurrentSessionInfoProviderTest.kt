package com.faire.layout.session

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.sessions.CurrentSessionInfoProvider
import com.faire.layout.sessions.RetailerSessionInfo
import com.faire.layout.users.RetailerUserTester
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LAYOUT_SERVICE)
@MiskTest(startService = true)
internal class CurrentSessionInfoProviderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var currentSessionInfoProvider: CurrentSessionInfoProvider

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `RetailerSessionInfo is correctly returned when employee is impersonating a retailer`() {
        val adminUser = retailerUserTesterFactory.create(isEmployee = true)
        adminUser.inSession(isEmployeeImpersonating = true) {
            val currentSessionInfo = currentSessionInfoProvider.get().orElse(null) as? RetailerSessionInfo
            assertThat(currentSessionInfo).isNotNull()
        }
    }
}
