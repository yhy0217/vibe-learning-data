package com.faire.shipping.pallet_brand_eligibility.ingest

import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

@TagProductArea(ProductArea.SHIPPING)
internal class PalletShippingBrandEligibilityIngestJob : MqJob
