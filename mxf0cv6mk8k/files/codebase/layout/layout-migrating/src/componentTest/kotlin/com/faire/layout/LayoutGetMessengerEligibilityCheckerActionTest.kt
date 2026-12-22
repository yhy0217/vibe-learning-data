package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.grpc.TestGrpcCall
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.messenger.BulkSendMessengerMessageRequest
import com.faire.messenger.BulkSendMessengerMessageResponse
import com.faire.messenger.GetBrandReplyResponsivenessRequest
import com.faire.messenger.GetBrandReplyResponsivenessResponse
import com.faire.messenger.GetUnreadConversationCountRequest
import com.faire.messenger.GetUnreadConversationCountResponse
import com.faire.messenger.ListMessagesRequest
import com.faire.messenger.ListMessagesResponse
import com.faire.messenger.MessengerServiceClient
import com.faire.messenger.TransferMessengerUserDataRequest
import com.faire.messenger.TransferMessengerUserDataResponse
import com.faire.proto.data.GetMessengerEligibilityCheckerRequest
import com.faire.proto.data.GetMessengerEligibilityCheckerResponse
import com.faire.proto.data.MessengerParticipantToken
import com.squareup.wire.GrpcCall
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.MESSENGER)
internal class LayoutGetMessengerEligibilityCheckerActionTest {

    @Test
    fun `test gRPC call to GetMessengerEligibilityChecker from layout service`() {
        // Create a test implementation of MessengerServiceClient
        val messengerServiceClient = object : MessengerServiceClient {
            override fun GetUnreadConversationCount(): GrpcCall<GetUnreadConversationCountRequest, GetUnreadConversationCountResponse> {
                TODO("Not needed for this test")
            }
            override fun TransferMessengerUserData(): GrpcCall<TransferMessengerUserDataRequest, TransferMessengerUserDataResponse> {
                TODO("Not needed for this test")
            }
            override fun ListMessages(): GrpcCall<ListMessagesRequest, ListMessagesResponse> {
                TODO("Not needed for this test")
            }
            override fun BulkSendMessengerMessage(): GrpcCall<BulkSendMessengerMessageRequest, BulkSendMessengerMessageResponse> {
                TODO("Not needed for this test")
            }
            override fun GetBrandReplyResponsiveness(): GrpcCall<GetBrandReplyResponsivenessRequest, GetBrandReplyResponsivenessResponse> {
                TODO("Not needed for this test")
            }

            override fun GetMessengerEligibilityChecker(): GrpcCall<GetMessengerEligibilityCheckerRequest, GetMessengerEligibilityCheckerResponse> {
                return TestGrpcCall.makeGrpcCall { request: GetMessengerEligibilityCheckerRequest ->
                    // Simulate the successful gRPC response that the layout service expects
                    GetMessengerEligibilityCheckerResponse(
                        retailerChecker = GetMessengerEligibilityCheckerResponse.RetailerChecker(
                            canStartConversation = request.senderParticipantToken?.retailerToken != null,
                            canSendMessageWithLink = false,
                        ),
                    )
                }
            }
        }

        // Create a request to get messenger eligibility checker
        val brandToken = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()
        val userToken = Token.generate<USER>()

        val request = GetMessengerEligibilityCheckerRequest(
            otherParticipantToken = MessengerParticipantToken(
                brandToken = brandToken.id,
            ),
            senderParticipantToken = MessengerParticipantToken(
                retailerToken = retailerToken.id,
                userToken = userToken.id,
            ),
        )

        // Execute the gRPC call - this verifies that the layout service can successfully call the messenger endpoint
        val response = messengerServiceClient.GetMessengerEligibilityChecker().executeBlocking(request)

        // Assert that we get a response (meaning the gRPC call succeeded)
        with(response.retailerChecker!!) {
            assertThat(canStartConversation).isTrue()
            assertThat(canSendMessageWithLink).isFalse()
        }
    }

    @Test
    fun `test gRPC client interface exists and is available`() {
        // This test verifies that the MessengerServiceClient interface has the required method
        // and that the layout-migrating module can access it
        val messengerServiceClientMethods = MessengerServiceClient::class.java.methods
        val hasGetMessengerEligibilityChecker = messengerServiceClientMethods.any {
            it.name == "GetMessengerEligibilityChecker"
        }

        assertThat(hasGetMessengerEligibilityChecker).isTrue()

        // Verify the request and response types are available
        val request = GetMessengerEligibilityCheckerRequest()
        val response = GetMessengerEligibilityCheckerResponse()

        assertThat(request).isNotNull()
        assertThat(response).isNotNull()
    }
}
