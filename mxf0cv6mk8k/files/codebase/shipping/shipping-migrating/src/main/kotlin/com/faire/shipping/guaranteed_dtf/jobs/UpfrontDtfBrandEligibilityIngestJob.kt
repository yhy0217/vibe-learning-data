package com.faire.shipping.guaranteed_dtf.jobs

import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

@TagProductArea(ProductArea.DUTIES)
class UpfrontDtfBrandEligibilityIngestJob : MqJob
