package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.fromJson
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shopify.ShopifySellingPlanGroupWebhookBody
import com.google.gson.FieldNamingPolicy
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class ShopifySellingPlanGroupWebhookBodyTest {
    private val gson: Gson = GsonBuilder()
        .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
        .create()

    @Test
    fun `snake case body fields decode without depending on the payload's selling plans`() {
        val body = gson.fromJson<ShopifySellingPlanGroupWebhookBody>(
            """{
                "id": 123,
                "admin_graphql_api_id": "gid://shopify/SellingPlanGroup/123",
                "name": "Preorder",
                "merchant_code": "preorder",
                "app_id": "456",
                "selling_plans": [{"name": "No id or category", "delivery_policy": {"fulfillment_trigger": "asap"}}]
            }""",
        )

        with(body) {
            assertThat(id).isEqualTo(123L)
            assertThat(adminGraphqlApiId).isEqualTo("gid://shopify/SellingPlanGroup/123")
            assertThat(name).isEqualTo("Preorder")
            assertThat(merchantCode).isEqualTo("preorder")
            assertThat(appId).isEqualTo("456")
        }
    }
}
