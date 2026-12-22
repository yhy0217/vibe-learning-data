package com.faire.product.attribute_coverage.test_rule

import com.faire.brand.BrandBuilderBuildEntitiesTestModule
import com.faire.brand.BrandBuilderBuildFeatureTestModule
import com.faire.brand.BrandUserTestersTestModule
import com.faire.brand.faire_plus.BrandFairePlusServiceModule
import com.faire.brand.faire_plus.DbBrandFairePlusDetails
import com.faire.brand.homepage_banners.DbBrandHomepageNotification
import com.faire.brand.homepage_banners.TestBrandHomepageBannersModule
import com.faire.carts.account_user_deactivation.AccountUserDeactivationEventPublisherModule
import com.faire.categories.BackendSearchCategoryTreeModule
import com.faire.category.BackendFaireCategoryTreeProviderModule
import com.faire.category.CoreCategoryTreeModule
import com.faire.category.CoreCategoryTreeNavigationCriteriaModule
import com.faire.category.ProductCategoryPathIdentifierDataLoaderModule
import com.faire.category.navigation.BackendActiveCriteriaWithLinkedNodesProviderModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.localization.persistence.CachingLocalizationDynamoModule
import com.faire.core.session.UserSessionCurrencyProviderModule
import com.faire.crm.BrandRelationshipSourceOfTruthCheckerModule
import com.faire.product.ProductBuilderEntitiesTestModule
import com.faire.product.ProductBuilderFeatureTestModule
import com.faire.product.attribute_coverage.BrandProductAttributeCoverageModule
import com.faire.retailers.AddressSignupSupportFeatureTestModule
import com.faire.retailers.BackendApparelRetailerCheckerModule
import com.faire.storelocator.TopAlexaDomainsModule
import com.faire.terms_of_service.TestTermsOfServiceModule
import com.faire.test.feature.FeatureTestModule
import com.faire.users.UserSignUpServiceModule
import com.faire.vendor.zendesk.FakeZendeskClientModule

internal object AttributeCoverageIntegrationTestModule : FeatureTestModule(
    entityRoots = setOf(
        DbBrandFairePlusDetails::class,
        DbBrandHomepageNotification::class,
    ),
    includes = listOf(
        BrandProductAttributeCoverageModule,
        TestBrandHomepageBannersModule,
        BrandFairePlusServiceModule,
        FakeZendeskClientModule,
        TestTermsOfServiceModule,
        FakeRetailersPosInternalClientModule,
        BrandBuilderBuildFeatureTestModule,
        BrandBuilderBuildEntitiesTestModule,
        ProductBuilderFeatureTestModule,
        ProductBuilderEntitiesTestModule,
        BrandUserTestersTestModule,
        AddressSignupSupportFeatureTestModule,
        BackendSearchCategoryTreeModule,
        BackendFaireCategoryTreeProviderModule,
        CoreCategoryTreeModule,
        CoreCategoryTreeNavigationCriteriaModule,
        ProductCategoryPathIdentifierDataLoaderModule,
        BackendActiveCriteriaWithLinkedNodesProviderModule,
        CachingLocalizationDynamoModule,
        UserSessionCurrencyProviderModule,
        BrandRelationshipSourceOfTruthCheckerModule,
        AccountUserDeactivationEventPublisherModule,
        BackendApparelRetailerCheckerModule,
        UserSignUpServiceModule,
        TopAlexaDomainsModule,
    ),
    overrides = listOf(TestStringTranslatorModule),
)
