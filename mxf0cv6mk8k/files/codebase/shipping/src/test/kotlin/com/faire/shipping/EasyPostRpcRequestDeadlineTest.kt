package com.faire.shipping

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.insurance.actions.BuyShipmentInsuranceRPCAction
import com.faire.shipping.estimates.actions.GetShippingEstimatesRPCAction
import com.faire.shipping.proto.BuyAndCreateBuybackShipmentsRpcRequest
import com.faire.shipping.proto.BuyAndCreateReturnShipmentsRpcRequest
import com.faire.shipping.proto.BuyShipmentInsuranceRpcRequest
import com.faire.shipping.proto.BuySwfRateRpcRequest
import com.faire.shipping.proto.GetShippingEstimatesRequest
import com.faire.shipping.proto.GetSwfRatesForReportingRpcRequest
import com.faire.shipping.proto.GetSwfRatesRpcRequest
import com.faire.shipping.rates.actions.BuySwfRateRPCAction
import com.faire.shipping.rates.actions.GetSwfRatesForReportingRPCAction
import com.faire.shipping.rates.actions.GetSwfRatesRPCAction
import com.faire.shipping.rates.actions.GetSwfRatesUnfilteredRPCAction
import com.faire.shipping.shipments.actions.BuyAndCreateBuybackShipmentsRPCAction
import com.faire.shipping.shipments.actions.BuyAndCreateReturnShipmentsRPCAction
import com.faire.vendor.easypost.EasyPostTimeouts
import com.faire.webserver.Deadline
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.util.concurrent.TimeUnit
import java.util.stream.Stream

@TagProductArea(ProductArea.SHIPPING)
internal class EasyPostRpcRequestDeadlineTest {

    @ParameterizedTest
    @MethodSource("rpcDeadlineCases")
    fun `RPC uses shared EasyPost RPC request deadline`(case: RpcDeadlineCase) {
        val deadlineSeconds = deadlineSeconds(
            klass = case.klass,
            methodName = case.methodName,
            parameterTypes = case.parameterTypes.toTypedArray(),
        )

        assertThat(deadlineSeconds)
            .isGreaterThanOrEqualTo(EasyPostTimeouts.HIGHER_TIMEOUT_SECONDS)
        assertThat(deadlineSeconds)
            .isEqualTo(EasyPostTimeouts.EASYPOST_RPC_REQUEST_DEADLINE_SECONDS)
    }

    private fun deadlineSeconds(
        klass: Class<*>,
        methodName: String,
        parameterTypes: Array<Class<*>>,
    ): Long {
        val annotation = klass.getDeclaredMethod(methodName, *parameterTypes).getAnnotation(Deadline::class.java)
        requireNotNull(annotation) { "$methodName must declare @Deadline" }
        require(annotation.timeUnit == TimeUnit.SECONDS) {
            "$methodName @Deadline must use SECONDS (got ${annotation.timeUnit})"
        }
        return annotation.time
    }

    internal data class RpcDeadlineCase(
        val description: String,
        val klass: Class<*>,
        val methodName: String,
        val parameterTypes: List<Class<*>>,
    ) {
        override fun toString(): String = description
    }

    companion object {
        @JvmStatic
        fun rpcDeadlineCases(): Stream<RpcDeadlineCase> = listOf(
            RpcDeadlineCase(
                description = "BuySwfRateRPCAction.BuySwfRate",
                klass = BuySwfRateRPCAction::class.java,
                methodName = "BuySwfRate",
                parameterTypes = listOf(BuySwfRateRpcRequest::class.java),
            ),
            RpcDeadlineCase(
                description = "GetSwfRatesRPCAction.GetSwfRates",
                klass = GetSwfRatesRPCAction::class.java,
                methodName = "GetSwfRates",
                parameterTypes = listOf(GetSwfRatesRpcRequest::class.java),
            ),
            RpcDeadlineCase(
                description = "GetSwfRatesUnfilteredRPCAction.GetSwfRatesUnfiltered",
                klass = GetSwfRatesUnfilteredRPCAction::class.java,
                methodName = "GetSwfRatesUnfiltered",
                parameterTypes = listOf(GetSwfRatesRpcRequest::class.java),
            ),
            RpcDeadlineCase(
                description = "GetSwfRatesForReportingRPCAction.GetSwfRatesForReporting",
                klass = GetSwfRatesForReportingRPCAction::class.java,
                methodName = "GetSwfRatesForReporting",
                parameterTypes = listOf(GetSwfRatesForReportingRpcRequest::class.java),
            ),
            RpcDeadlineCase(
                description = "BuyShipmentInsuranceRPCAction.BuyShipmentInsurance",
                klass = BuyShipmentInsuranceRPCAction::class.java,
                methodName = "BuyShipmentInsurance",
                parameterTypes = listOf(BuyShipmentInsuranceRpcRequest::class.java),
            ),
            RpcDeadlineCase(
                description = "BuyAndCreateReturnShipmentsRPCAction.BuyAndCreateReturnShipments",
                klass = BuyAndCreateReturnShipmentsRPCAction::class.java,
                methodName = "BuyAndCreateReturnShipments",
                parameterTypes = listOf(BuyAndCreateReturnShipmentsRpcRequest::class.java),
            ),
            RpcDeadlineCase(
                description = "BuyAndCreateBuybackShipmentsRPCAction.BuyAndCreateBuybackShipments",
                klass = BuyAndCreateBuybackShipmentsRPCAction::class.java,
                methodName = "BuyAndCreateBuybackShipments",
                parameterTypes = listOf(BuyAndCreateBuybackShipmentsRpcRequest::class.java),
            ),
            RpcDeadlineCase(
                description = "GetShippingEstimatesRPCAction.GetShippingEstimates",
                klass = GetShippingEstimatesRPCAction::class.java,
                methodName = "GetShippingEstimates",
                parameterTypes = listOf(GetShippingEstimatesRequest::class.java),
            ),
        ).stream()
    }
}
