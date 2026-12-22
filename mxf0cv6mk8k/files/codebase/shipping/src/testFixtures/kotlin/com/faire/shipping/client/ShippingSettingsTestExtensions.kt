package com.faire.shipping.client

import com.faire.proto.shipping.api.BrandShippingAutoReimbursementPolicyExpansionCohortResolution.Resolution
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipmentSetting.AUTO_REIMBURSEMENT_POLICY_EXPANSION_COHORT_RESOLUTION
import com.faire.settings.ShipmentSetting.AUTO_REIMBURSEMENT_POLICY_EXPANSION_UX_260925

fun SettingsMutator.setAutoReimbursementPolicyExpansionUx(enabled: Boolean) {
    writeSingleValue(AUTO_REIMBURSEMENT_POLICY_EXPANSION_UX_260925, enabled)
}

fun SettingsMutator.setAutoReimbursementPolicyExpansionCohortResolution(value: Resolution) {
    writeSingleValue(AUTO_REIMBURSEMENT_POLICY_EXPANSION_COHORT_RESOLUTION, value)
}
