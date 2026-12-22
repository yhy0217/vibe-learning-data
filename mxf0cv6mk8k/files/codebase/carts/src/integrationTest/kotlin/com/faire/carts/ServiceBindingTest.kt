package com.faire.carts

import com.faire.carts.CartsAppModule.Companion.CARTS_APP_NAME
import com.faire.carts.v2.cart_summary.CartSummaryLineItemsService
import com.faire.core.env.ContainerType
import com.faire.core.env.FakeAwsRegions
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.DeploymentContext
import com.faire.misk.common.ServiceBindingBaseTest
import misk.config.MiskConfig
import wisp.deployment.TESTING

@TagProductArea(ProductArea.CART)
internal class ServiceBindingTest : ServiceBindingBaseTest(
    serviceModule = CartsAppModule(
        deploymentContext = DeploymentContext(
            deployment = TESTING,
            containerType = ContainerType.DEVELOPMENT,
            region = FakeAwsRegions.create(),
        ),
        config = MiskConfig.load(CARTS_APP_NAME, TESTING),
    ),
    databaseType = DatabaseType.COCKROACHDB,
    additionalServiceVerifications = { injector ->
        injector.getInstance(CartSummaryLineItemsService::class.java)
    },
) {
    // base class declares this with ReplicatedEntitiesAction because only carts uses it, so we exclude it here
    override val knownUnboundWebActionQualifiedNames = setOf<String>()

    override val knownUnmappedDatabaseTableNames: Collection<String> = setOf(
        "brand_loyalty_program_enrollment_cycles",
        "category_tree_node_brands_v2",
        "order_items",
        "promoted_placement_reward_states",
    )
}
