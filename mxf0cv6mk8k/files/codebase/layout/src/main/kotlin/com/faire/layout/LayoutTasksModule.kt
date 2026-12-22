package com.faire.layout

import com.faire.backfila.client.BackfillModule
import com.faire.common.DateTimes
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.category_page.LayoutActiveRetailerCategoryPageForceGeneratorBackfill
import com.faire.layout.generation.CategoryPageLayoutCalculatorJob
import com.faire.layout.generation.CategoryPageLayoutCalculatorRefreshJob
import com.faire.layout.generation.HomepageLayoutCalculatorBackfillJob
import com.faire.layout.generation.HomepageLayoutCalculatorInactiveJob
import com.faire.layout.generation.HomepageLayoutCalculatorJob
import com.faire.layout.generation.HomepageLayoutCalculatorRefreshJob
import com.faire.layout.generation.MarketHomepageLayoutCalculatorJob
import com.faire.layout.generation.PriorityHomepageLayoutCalculatorJob
import com.faire.layout.generation.PriorityLayoutCalculatorV2Job
import com.faire.layout.homepage.page_generation.LayoutActiveRetailerHomepageForceGeneratorTaskV2
import com.faire.layout.homepage.page_generation.LayoutGenerationJobsRequestedJob
import com.faire.layout.homepage.page_generation.LayoutGenerationJobsRequestedJobHandler
import com.faire.layout.homepage.page_generation.LayoutRetailerHomepageRefreshJobHandler
import com.faire.layout.homepage.page_generation.RetailerHomepageRefreshJob
import com.faire.layout.homepage.page_generation.RetailerHomepageRefreshTask
import com.faire.layout.migrating.GlobalLayoutCalculatorJob
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.product.ProductOptionsWireCacheHealJob
import com.faire.layout.product.ProductOptionsWireCacheHealJobHandler
import com.faire.layout.search.SearchMissionEmailCandidateJob
import com.faire.layout.search.SearchMissionEmailCandidateJobHandler
import com.faire.layout.thematic_ideas.BatchThematicIdeasGenerationJob
import com.faire.layout.thematic_ideas.BatchThematicIdeasGenerationJobHandler
import com.faire.layout.thematic_ideas.BatchThematicIdeasGenerationTask
import com.faire.layout.thematic_ideas.GenerateRetailerThematicIdeasJob
import com.faire.layout.thematic_ideas.GenerateRetailerThematicIdeasJobHandler
import com.faire.layout.thematic_ideas.NuxAndOpeningSoonThematicIdeasBackfill
import com.faire.layout.thematic_ideas.RetailerSignUpThematicIdeasEventConsumer
import com.faire.seo.tasks.ai_content.discover_page.DiscoverPageMetaDescriptionJob
import com.faire.seo.tasks.ai_content.discover_page.DiscoverPageMetaDescriptionJobHandler
import com.faire.seo.tasks.ai_content.discover_page.DiscoverPageMetaDescriptionSampleExportTask
import com.faire.seo.tasks.ai_content.discover_page.DiscoverPageMetaDescriptionTask
import com.faire.tasks.RecoveryMethod
import com.faire.tasks.TaskConfiguration
import java.time.Duration

private const val THEMATIC_IDEAS_MAX_RETRIES = 3
private const val SEARCH_MISSION_EMAIL_CANDIDATE_CONSUMER_COUNT = 5

object LayoutTasksModule : KAbstractModule() {
    override fun configure() {
        install(BackfillModule.create<LayoutActiveRetailerHomepageForceGeneratorTaskV2>())
        install(BackfillModule.create<LayoutActiveRetailerCategoryPageForceGeneratorBackfill>())
        install(BackfillModule.create<NuxAndOpeningSoonThematicIdeasBackfill>())

        install(
            TaskConfiguration
                .builder<GlobalLayoutCalculatorTask>()
                .withCronSchedule("30 2 * * *", DateTimes.PACIFIC_TIMEZONE)
                .maxTimeSinceLastSuccessfulRun(Duration.ofDays(2))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )

        install(
            TaskConfiguration
                .builder<RetailerHomepageRefreshTask>()
                .withCronSchedule("0 18 * * *", DateTimes.PACIFIC_TIMEZONE)
                .maxTimeSinceLastSuccessfulRun(Duration.ofDays(2))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )

        install(
            TaskConfiguration
                .builder<BatchThematicIdeasGenerationTask>()
                .withCronSchedule("0 3 * * *", DateTimes.PACIFIC_TIMEZONE) // placeholder — confirm slot
                .maxTimeSinceLastSuccessfulRun(Duration.ofDays(2))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<GlobalLayoutCalculatorJob>()
                .queueName("global-layout-calculator")
                .maximumAgeOfOldestJob(Duration.ofMinutes(2))
                .jobPriority(JobPriority.NORMAL)
                .consumersPerWorker(4)
                .handlerClass<GlobalLayoutCalculatorJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<CategoryPageLayoutCalculatorJob>()
                .queueName("category-page-layout-calculator")
                .maximumAgeOfOldestJob(Duration.ofMinutes(2))
                .jobPriority(JobPriority.NORMAL)
                .consumersPerWorker(4)
                .handlerClass<LayoutCalculatorV2JobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<PriorityLayoutCalculatorV2Job>()
                .queueName("priority-layout-calculator-v2")
                .jobPriority(JobPriority.NORMAL)
                .consumersPerWorker(5)
                .handlerClass<LayoutCalculatorV2JobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<HomepageLayoutCalculatorJob>()
                .queueName("home-page-layout-calculator-v2")
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(3)
                .handlerClass<LayoutCalculatorV2JobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<HomepageLayoutCalculatorInactiveJob>()
                .queueName("home-page-layout-calculator-inactive")
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(2)
                .handlerClass<LayoutCalculatorV2JobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<HomepageLayoutCalculatorRefreshJob>()
                .queueName("home-page-layout-calculator-refresh")
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(16)
                .handlerClass<LayoutCalculatorV2JobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<CategoryPageLayoutCalculatorRefreshJob>()
                .queueName("category-page-layout-calculator-refresh")
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(10)
                .handlerClass<LayoutCalculatorV2JobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<PriorityHomepageLayoutCalculatorJob>()
                .queueName("priority-home-page-layout-calculator-v2")
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(5)
                .handlerClass<LayoutCalculatorV2JobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<MarketHomepageLayoutCalculatorJob>()
                .queueName("market-home-page-layout-calculator-v2")
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(24)
                .handlerClass<LayoutCalculatorV2JobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<RetailerHomepageRefreshJob>()
                .queueName("retailer-homepage-refresh")
                .maximumAgeOfOldestJob(Duration.ofMinutes(2))
                .jobPriority(JobPriority.EXTRA_LOW)
                .consumersPerWorker(1)
                .handlerClass<LayoutRetailerHomepageRefreshJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<HomepageLayoutCalculatorBackfillJob>()
                .queueName("retailer-homepage-backfill")
                .jobPriority(JobPriority.EXTRA_LOW)
                .defaultConsumerCount(20)
                .handlerClass<LayoutCalculatorV2JobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<LayoutGenerationJobsRequestedJob>()
                .queueName("layout-generation-jobs-requested")
                .maximumAgeOfOldestJob(Duration.ofMinutes(2))
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(4)
                .handlerClass<LayoutGenerationJobsRequestedJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ProductOptionsWireCacheHealJob>()
                .queueName("product-options-wire-cache-heal")
                .jobPriority(JobPriority.EXTRA_LOW)
                .handlerClass<ProductOptionsWireCacheHealJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<GenerateRetailerThematicIdeasJob>()
                .queueName("generate-retailer-thematic-ideas")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<GenerateRetailerThematicIdeasJobHandler>()
                .defaultConsumerCount(5) // placeholder — no real signup-rate numbers yet
                .maxAttempts(THEMATIC_IDEAS_MAX_RETRIES)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<BatchThematicIdeasGenerationJob>()
                .queueName("batch-thematic-ideas-generation")
                .maximumAgeOfOldestJob(Duration.ofMinutes(2))
                .jobPriority(JobPriority.EXTRA_LOW)
                .consumersPerWorker(1)
                .handlerClass<BatchThematicIdeasGenerationJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<SearchMissionEmailCandidateJob>()
                .queueName("search-mission-email-candidate")
                .jobPriority(JobPriority.EXTRA_LOW)
                .defaultConsumerCount(SEARCH_MISSION_EMAIL_CANDIDATE_CONSUMER_COUNT)
                .handlerClass<SearchMissionEmailCandidateJobHandler>()
                .buildModule(),
        )

        install(BatchEventConsumerModule.create<RetailerSignUpThematicIdeasEventConsumer>())

        install(
            TaskConfiguration
                .builder<DiscoverPageMetaDescriptionTask>()
                .withCronSchedule("0 2 1 * *", DateTimes.PACIFIC_TIMEZONE)
                .maxTimeSinceLastSuccessfulRun(Duration.ofDays(35))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )

        install(
            TaskConfiguration
                .builder<DiscoverPageMetaDescriptionSampleExportTask>()
                .manual()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<DiscoverPageMetaDescriptionJob>()
                .queueName("discover-page-meta-description")
                .handlerClass<DiscoverPageMetaDescriptionJobHandler>()
                .messageDelayMillis(200)
                .buildModule(),
        )
    }
}
