// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.listing_quality

import com.faire.core.jobqueue.MqJob
import com.faire.persistence.Id
import com.faire.product_listing_quality.DbProductListingQualityIssue

/** issue that has been resolved where we want to fetch resolution attribution from DbProductLastUpdateSource */
internal data class ApplyListingQualityResolutionAttributionJob(
    val issueId: Id<DbProductListingQualityIssue>,
) : MqJob
