package com.faire.layout_compiler.product_tiles.producers

import com.faire.layout.retailers.RetailerMilestoneDataLoader
import com.faire.layout.retailers.toUserMilestone
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.UserMilestone
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitServiceRetailer
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder.Companion.RELEVANT_RETAILER_MILESTONES
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class InsiderRetailerMilestoneProducer @Inject internal constructor(
    private val retailerMilestoneDataLoader: RetailerMilestoneDataLoader,
) : Producer {
    @Produces
    fun produces(insiderBenefitServiceRetailer: InsiderBenefitServiceRetailer?): List<UserMilestone> {
        if (insiderBenefitServiceRetailer == null) return listOf()

        return RELEVANT_RETAILER_MILESTONES
            .mapNotNull { retailerMilestoneDataLoader.getRetailerMilestone(insiderBenefitServiceRetailer.token, it) }
            .toUserMilestone()
            .toList()
    }
}
