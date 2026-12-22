package com.faire.misk.logging

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.core.test.GetGrpcTestRequest
import com.faire.misk.core.test.GetGrpcTestResponse
import com.faire.misk.web.marshall.RequestHolder
import com.squareup.wire.MessageSink
import com.squareup.wire.MessageSource
import io.mockk.mockk
import misk.asAction
import misk.scope.ActionScoped
import misk.web.DispatchMechanism
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.WEBSERVER)
internal class RpcRequestHolderInterceptorTest {

    private val actionScopedRequestHolder: ActionScoped<RequestHolder> = mockk()
    private val factory = RpcRequestHolderInterceptor.Factory(actionScopedRequestHolder)

    @Test
    fun `returns interceptor for unary gRPC action`() {
        val action = TestActions::unaryGrpc.asAction(DispatchMechanism.GRPC)
        assertThat(factory.create(action)).isNotNull()
    }

    @Test
    fun `returns null for server streaming gRPC action`() {
        val action = TestActions::serverStreamingGrpc.asAction(DispatchMechanism.GRPC)
        assertThat(factory.create(action)).isNull()
    }

    @Test
    fun `returns null for client streaming gRPC action`() {
        val action = TestActions::clientStreamingGrpc.asAction(DispatchMechanism.GRPC)
        assertThat(factory.create(action)).isNull()
    }

    @Test
    fun `returns null for non-gRPC action`() {
        val action = TestActions::httpPost.asAction(DispatchMechanism.POST)
        assertThat(factory.create(action)).isNull()
    }
}

private class TestActions {
    fun unaryGrpc(request: GetGrpcTestRequest): GetGrpcTestResponse =
        GetGrpcTestResponse(id = request.id)

    fun serverStreamingGrpc(
        request: GetGrpcTestRequest,
        sink: MessageSink<GetGrpcTestResponse>,
    ) {
        sink.write(GetGrpcTestResponse(id = request.id))
    }

    fun clientStreamingGrpc(source: MessageSource<GetGrpcTestRequest>): GetGrpcTestResponse {
        val msg = source.read()
        return GetGrpcTestResponse(id = msg?.id)
    }

    fun httpPost(request: GetGrpcTestRequest): GetGrpcTestResponse =
        GetGrpcTestResponse(id = request.id)
}
