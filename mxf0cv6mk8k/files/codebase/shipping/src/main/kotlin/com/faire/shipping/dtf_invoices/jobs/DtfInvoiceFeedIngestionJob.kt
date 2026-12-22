package com.faire.shipping.dtf_invoices.jobs

import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.dtf_invoices.service.DtfInvoiceFeed

@TagProductArea(ProductArea.DUTIES)
internal data class DtfInvoiceFeedIngestionJob(val feed: DtfInvoiceFeed) : MqJob
