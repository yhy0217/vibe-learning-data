package com.faire.carts.producers.qualifiers

import jakarta.inject.Qualifier

/**
 * Qualifier annotation for injecting the map of brand token to [com.faire.proto.data.ApplicableMembershipBenefits]
 * with insider shipping and duties benefits stripped for DDP-whitelisted brands.
 */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
internal annotation class DdpAdjustedApplicableBenefitsByBrand
