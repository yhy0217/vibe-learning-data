package com.faire.layout

import com.faire.core.env.ContainerType
import com.faire.core.env.FakeAwsRegions
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.wire.WireFilterBindingAssertions
import com.faire.misk.DeploymentContext
import com.faire.proto.data.BrandPageLayoutResponse
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsResponse
import com.faire.proto.data.GetBrandPageSDUIRefinementsResponse
import com.faire.proto.data.ProductPageLayoutResponse
import com.faire.proto.data.ProductPageResponse
import com.faire.settings.TestSettingsDynamoModule
import com.google.inject.Guice
import com.google.inject.Stage
import misk.config.MiskConfig
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class PageWireFilterBindingTest {
    @Test
    fun `top-level page response protos match only global filters`() {
        val module = LayoutAppModule(
            deploymentContext = DeploymentContext(
                deployment = TESTING,
                containerType = ContainerType.DEVELOPMENT,
                region = FakeAwsRegions.create(),
            ),
            config = MiskConfig.load(LayoutAppModule.LAYOUT_APP_NAME, TESTING),
        )

        WireFilterBindingAssertions.assertNoUnexpectedTopLevelPageFilters(
            injector = Guice.createInjector(Stage.DEVELOPMENT, module, TestSettingsDynamoModule()),
            responseTypes = listOf(
                ProductPageResponse::class.java,
                ProductPageLayoutResponse::class.java,
                BrandPageLayoutResponse::class.java,
                GetBrandPageSDUIFilteredComponentsResponse::class.java,
                GetBrandPageSDUIRefinementsResponse::class.java,
            ),
        )
    }
}
