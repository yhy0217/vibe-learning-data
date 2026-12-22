package com.faire.unlisted_products.actions

import com.faire.carts.TestCartsAppModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.web.WebActionHandlerTester
import com.faire.test.ReusableModules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.jvm.javaMethod

@MiskTest(startService = true)
@TagProductArea(ProductArea.UNLISTED_PRODUCTS)
internal class UnlistedProductsWebActionsTest {
    @MiskTestModule
    private val module = ReusableModules.combine(TestCartsAppModule(), WebActionHandlerTester.Module)

    @Inject
    private lateinit var webActionHandlerTester: WebActionHandlerTester

    @Test
    fun `API methods should go to the correct handlers`() {
        assertThat(webActionHandlerTester.handlerFor("GET", "/api/unlisted-products"))
            .isEqualTo(GetUnlistedProductsAction::getUnlistedProducts.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("POST", "/api/unlisted-products"))
            .isEqualTo(CreateOrUpdateUnlistedProductsAction::createOrUpdateUnlistedProducts.javaMethod)
        assertThat(webActionHandlerTester.handlerFor("POST", "/api/unlisted-products/accept"))
            .isEqualTo(AcceptUnlistedProductsAction::acceptUnlistedProducts.javaMethod)
    }
}
