package com.faire.shipping.documents

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT_DOCUMENT
import com.faire.core.jobqueue.MqJob

internal data class DeleteShipmentDocumentsJob(
    val shipmentDocumentTokens: List<Token<SHIPMENT_DOCUMENT>>,
) : MqJob
