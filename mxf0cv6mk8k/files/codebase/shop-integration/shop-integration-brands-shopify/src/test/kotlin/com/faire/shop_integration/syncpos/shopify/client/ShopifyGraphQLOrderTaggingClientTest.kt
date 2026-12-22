package com.faire.shop_integration.syncpos.shopify.client

import com.faire.api.isIllegalStateException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.syncpos.PosCredentials
import com.graphql.client.shopify.generated.AddTags
import com.graphql.client.shopify.generated.RemoveTags
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import com.graphql.client.shopify.generated.addtags.TagsAddPayload as AddTagsGraphQLTagsAddPayload
import com.graphql.client.shopify.generated.addtags.UserError as AddTagsGraphQLUserError
import com.graphql.client.shopify.generated.removetags.TagsRemovePayload as RemoveTagsGraphQLTagsRemovePayload
import com.graphql.client.shopify.generated.removetags.UserError as RemoveTagsGraphQLUserError

private const val ORDER_EXTERNAL_ID = "12345"
private const val TAG = "test-tag"
private val POS_CREDENTIALS = PosCredentials(
    accessToken = "access-token",
    merchantId = "merchant-id",
)

@TagProductArea(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
internal class ShopifyGraphQLOrderTaggingClientTest {
    private val shopifyGraphQLClient = mockk<ShopifyGraphQLClient>()
    private val client = ShopifyGraphQLOrderTaggingClient(shopifyGraphQLClient)

    @Test
    fun `addTag with Order does not exist userError returns without throwing`() {
        every { shopifyGraphQLClient.execute(any(), any<AddTags>()) } returns AddTags.Result(
            tagsAdd = AddTagsGraphQLTagsAddPayload(
                userErrors = listOf(
                    AddTagsGraphQLUserError(
                        field = listOf("id"),
                        message = "Order does not exist",
                    ),
                ),
            ),
        )

        assertThatCode {
            client.addTag(POS_CREDENTIALS, ORDER_EXTERNAL_ID, TAG)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `removeTag with Order does not exist userError returns without throwing`() {
        every { shopifyGraphQLClient.execute(any(), any<RemoveTags>()) } returns RemoveTags.Result(
            tagsRemove = RemoveTagsGraphQLTagsRemovePayload(
                userErrors = listOf(
                    RemoveTagsGraphQLUserError(
                        field = listOf("id"),
                        message = "Order does not exist",
                    ),
                ),
            ),
        )

        assertThatCode {
            client.removeTag(POS_CREDENTIALS, ORDER_EXTERNAL_ID, TAG)
        }.doesNotThrowAnyException()
    }

    @Test
    fun `addTag with other userError throws IllegalStateException`() {
        every { shopifyGraphQLClient.execute(any(), any<AddTags>()) } returns AddTags.Result(
            tagsAdd = AddTagsGraphQLTagsAddPayload(
                userErrors = listOf(
                    AddTagsGraphQLUserError(
                        field = listOf("tags"),
                        message = "Tag is invalid",
                    ),
                ),
            ),
        )

        assertThatThrownBy {
            client.addTag(POS_CREDENTIALS, ORDER_EXTERNAL_ID, TAG)
        }.isIllegalStateException()
    }

    @Test
    fun `removeTag with other userError throws IllegalStateException`() {
        every { shopifyGraphQLClient.execute(any(), any<RemoveTags>()) } returns RemoveTags.Result(
            tagsRemove = RemoveTagsGraphQLTagsRemovePayload(
                userErrors = listOf(
                    RemoveTagsGraphQLUserError(
                        field = listOf("tags"),
                        message = "Tag is invalid",
                    ),
                ),
            ),
        )

        assertThatThrownBy {
            client.removeTag(POS_CREDENTIALS, ORDER_EXTERNAL_ID, TAG)
        }.isIllegalStateException()
    }
}
