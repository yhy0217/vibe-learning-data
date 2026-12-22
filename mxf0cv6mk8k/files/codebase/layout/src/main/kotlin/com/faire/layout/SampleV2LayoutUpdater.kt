package com.faire.layout

import com.faire.common.toToken
import com.faire.proto.data.LayoutElement
import com.faire.samples.RetailerSampleProgramEnrollmentChecker
import com.faire.samples.SampleProgramEnrollmentType
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Updating layout element for sample v2 exp
 */
@Singleton
class SampleV2LayoutUpdater @Inject internal constructor(
    private val retailerSampleProgramEnrollmentChecker: RetailerSampleProgramEnrollmentChecker,
) {
    fun updateForSampleV2(layoutElement: LayoutElement): LayoutElement? {
        val sampleProgramEnrollmentType = retailerSampleProgramEnrollmentChecker.getSampleProgramEnrollmentType(
            retailerToken = layoutElement.retailerIdentifier!!.toToken(),
        )

        return when (sampleProgramEnrollmentType) {
            SampleProgramEnrollmentType.NOT_ENROLLED -> null
            SampleProgramEnrollmentType.PILOT -> layoutElement
            SampleProgramEnrollmentType.FOOD_AND_BEV_RETAILER -> layoutElement
        }
    }
}
