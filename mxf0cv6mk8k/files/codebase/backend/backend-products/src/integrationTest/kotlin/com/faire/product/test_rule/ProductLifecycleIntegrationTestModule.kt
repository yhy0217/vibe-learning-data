package com.faire.product.test_rule

import com.faire.brand.BrandActivationRoutesFeatureTestModule
import com.faire.brand.BrandBuilderBuildEntitiesTestModule
import com.faire.brand.BrandBuilderBuildFeatureTestModule
import com.faire.brand.BrandCRUDServiceModule
import com.faire.brand.BrandFinderModule
import com.faire.brand.BrandGetFeatureTestModule
import com.faire.brand.BrandSignUpFeatureTestModule
import com.faire.brand.BrandUserTestersTestModule
import com.faire.brand.DbBrandProductCount
import com.faire.brand.admin.DbBrandAdminSettings
import com.faire.brand.brand_inbound_applications.FeatureBrandInboundApplicationCoreTestModule
import com.faire.brand.email_verification.TestBrandEmailVerificationModule
import com.faire.brand.fraud.BrandFraudModule
import com.faire.brand.idv.FakeBrandVerificationModule
import com.faire.brand.multi_users.BrandUserTeamManagementApiModule
import com.faire.brand.onboarding.BrandOnboardingApiModule
import com.faire.brand.onboarding_milestones.DbBrandOnboardingMilestone
import com.faire.brand.safety.DbBackendInternalProductReview
import com.faire.categories.BackendSearchCategoryTreeModule
import com.faire.category.BackendFaireCategoryTreeProviderModule
import com.faire.category.CoreCategoryTreeNavigationCriteriaModule
import com.faire.category.FeaturedCategoryToHeaderMatcherModule
import com.faire.category.RetailerCategoryProviderModule
import com.faire.category.navigation.BackendActiveCriteriaWithLinkedNodesProviderModule
import com.faire.cdn.TestCdnBackendModule
import com.faire.common.RetailerTokenProviderModule
import com.faire.common.test.ResettableFake
import com.faire.core.event.ServiceEventFixtureModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.dates.BusinessDaysDataLoaderModule
import com.faire.documents.TestDocumentsModule
import com.faire.email.AccountExecutiveEmailContactCalculatorModule
import com.faire.email.EmailAudienceLookupTestModule
import com.faire.email.EmailSendingTestModule
import com.faire.images.ImageApiModule
import com.faire.inalytics.client.InalyticsServiceClientModule
import com.faire.insider.InsiderEligibilityModule
import com.faire.orders.CoreShippingTimeEstimatorModule
import com.faire.privacy.BrandUserDeactivatorModule
import com.faire.privacy.DbUserDeactivation
import com.faire.privacy.RetailerAccountUserDeactivatorSlotModule
import com.faire.product.ProductBuilderEntitiesTestModule
import com.faire.product.ProductBuilderFeatureTestModule
import com.faire.product.ProductLifecycleStateChangeConsumerModule
import com.faire.promotional_events.CorePromotionalEventsModule
import com.faire.referrals.DbBrandLeadReferral
import com.faire.retailers.BackendApparelRetailerCheckerModule
import com.faire.retailers.BackendRetailerLookupModule
import com.faire.retailers.ClientEventLoggingExecutorModule
import com.faire.retailers.admin.AdminRobotCommenterModule
import com.faire.retailers.insider.MembershipPriceGroupPriceLookupModule
import com.faire.risk.FakeBrandActivationRuleModule
import com.faire.risk.brand_activation_rules.BrandBlockingRuleEvaluatorModule
import com.faire.scenario.TestScenarioDataResetter
import com.faire.scenario.TestScenarioReplayInitializer
import com.faire.slack.FakeSlackModule
import com.faire.test.feature.FeatureTestModule
import com.faire.test.feature.testers.AdminUserTestersTestModule
import com.faire.test.feature.testers.UserTestersTestModule
import com.faire.users.AccountUserEmailSubscriptionServiceModule
import com.faire.users.AdminUserTester
import com.faire.users.DbUserReference
import com.faire.users.MakerEditorUserTesterScenarioDataResetter
import com.faire.users.maker_editor.MakerEditorUserTester
import com.faire.vendor.whois.WhoisFakeModule
import com.faire.webserver.websocket.WebSocketsModule
import com.google.inject.assistedinject.FactoryModuleBuilder
import jakarta.inject.Inject

object ProductLifecycleIntegrationTestModule : FeatureTestModule(
    entityRoots = setOf(
        DbBackendInternalProductReview::class,
        DbBrandAdminSettings::class,
        DbBrandLeadReferral::class,
        DbBrandOnboardingMilestone::class,
        DbBrandProductCount::class,
        DbUserDeactivation::class,
        DbUserReference::class,
    ),
    includes = listOf(
        AccountExecutiveEmailContactCalculatorModule,
        AccountUserEmailSubscriptionServiceModule,
        AdminRobotCommenterModule,
        AdminUserTestersTestModule,
        BackendActiveCriteriaWithLinkedNodesProviderModule,
        BackendApparelRetailerCheckerModule,
        BackendFaireCategoryTreeProviderModule,
        BackendRetailerLookupModule,
        BackendSearchCategoryTreeModule,
        BrandActivationRoutesFeatureTestModule,
        BrandBlockingRuleEvaluatorModule,
        BrandBuilderBuildEntitiesTestModule,
        BrandBuilderBuildFeatureTestModule,
        BrandCRUDServiceModule,
        BrandFinderModule,
        BrandFraudModule,
        BrandGetFeatureTestModule,
        BrandOnboardingApiModule,
        BrandSignUpFeatureTestModule,
        BrandUserTeamManagementApiModule,
        BrandUserTestersTestModule,
        BusinessDaysDataLoaderModule,
        ClientEventLoggingExecutorModule,
        CoreCategoryTreeNavigationCriteriaModule,
        CorePromotionalEventsModule,
        CoreShippingTimeEstimatorModule,
        EmailAudienceLookupTestModule,
        EmailSendingTestModule,
        FakeBrandActivationRuleModule,
        FakeBrandVerificationModule,
        FeatureBrandInboundApplicationCoreTestModule,
        FeaturedCategoryToHeaderMatcherModule,
        ImageApiModule,
        InsiderEligibilityModule,
        MembershipPriceGroupPriceLookupModule,
        ProductBuilderEntitiesTestModule,
        ProductBuilderFeatureTestModule,
        ProductLifecycleScenarioModule,
        ProductLifecycleStateChangeConsumerModule,
        RetailerAccountUserDeactivatorSlotModule,
        RetailerCategoryProviderModule,
        RetailerTokenProviderModule,
        ServiceEventFixtureModule,
        TestBrandEmailVerificationModule,
        TestDocumentsModule,
        UserTestersTestModule,
    ),
    overrides = listOf(WebSocketsModule),
)

private object ProductLifecycleScenarioModule : KAbstractModule() {
    override fun configure() {
        install(BrandUserDeactivatorModule())
        install(FakeSlackModule())
        install(InalyticsServiceClientModule())
        install(TestCdnBackendModule())
        install(WhoisFakeModule())
        install(FactoryModuleBuilder().build(MakerEditorUserTester.AssistedInjectionFactory::class.java))
        bindSet<TestScenarioDataResetter<*>> {
            to<MakerEditorUserTesterScenarioDataResetter>()
        }
        bindSet<TestScenarioReplayInitializer> {
            to<AdminUserTester.Factory>()
        }
        bindSet<ResettableFake> {
            to<AdminScenarioReplayResetter>()
        }
    }
}

internal class AdminScenarioReplayResetter @Inject internal constructor(
    private val factory: AdminUserTester.Factory,
) : ResettableFake {
    override fun reset() = factory.initializeForReplay()
}
