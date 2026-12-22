package com.faire.shop_integration.onboarding

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.state_machine.StateMachine
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.INTEGRATION_ONBOARDING_STAGE_UNKNOWN
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.NOT_STARTED
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.PREFERENCES_SAVED
import com.faire.shop_integration.link.brand.DbBrandLink

/**
 * State machine for [DbBrandLink.integrationOnboardingStage]
 */
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal object BrandIntegrationOnboardingStageStateMachine :
    StateMachine<IntegrationOnboardingStage, DbBrandLink> by stateMachine

private val stateMachine = StateMachine.create<IntegrationOnboardingStage, DbBrandLink>(
    taggedHostClass = BrandIntegrationOnboardingStageStateMachine::class.java,
) {
    currentState { it.integrationOnboardingStage }

    state(NOT_STARTED) {
        addEntryMutation("Set integrationOnboardingStage to NOT_STARTED") { (entity, _) ->
            entity.integrationOnboardingStage = NOT_STARTED
        }
        addTransition(PREFERENCES_SAVED)
    }

    state(PREFERENCES_SAVED) {
        addEntryMutation("Set integrationOnboardingStage to PREFERENCES_SAVED") { (entity, _) ->
            entity.integrationOnboardingStage = PREFERENCES_SAVED
        }
        addTransition(NOT_STARTED)
    }

    state(INTEGRATION_ONBOARDING_STAGE_UNKNOWN) {
        addEntryMutation("Set integrationOnboardingStage to INTEGRATION_ONBOARDING_STAGE_UNKNOWN") { (entity, _) ->
            entity.integrationOnboardingStage = INTEGRATION_ONBOARDING_STAGE_UNKNOWN
        }
        addTransition(NOT_STARTED)
        addTransition(PREFERENCES_SAVED)
    }
}
