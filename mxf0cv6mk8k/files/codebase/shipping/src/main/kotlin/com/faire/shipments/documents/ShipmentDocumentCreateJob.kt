package com.faire.shipments.documents

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT_DOCUMENT_BATCH
import com.faire.core.jobqueue.MqJob
import com.faire.proto.shipping.ShipmentDocument

/**
 * Job to create a [com.faire.shipments.DbShipmentDocument].
 */
internal data class ShipmentDocumentCreateJob(
    val shipmentDocumentBatchToken: Token<SHIPMENT_DOCUMENT_BATCH>,
    val type: ShipmentDocument.Type,
    val fileName: String,
    val filePath: String,
    val fileExtension: ShipmentDocument.Extension,
    val brandToken: Token<BRAND>? = null,
) : MqJob
