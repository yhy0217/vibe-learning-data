# Event Consumer and Job Handler Setup Guide

- **URL**: https://app.notion.com/p/37d2efb5c25a80189c3bcdf9060771b1?pvs=204
- **Path**: Pillars / Ads Pods Hub / Ads Document Repository
- **Last Edited**: 2026-07-17T12:17:19.137Z

---

Here is the result of "fetch" for the Page with URL https://app.notion.com/p/37d2efb5c25a80189c3bcdf9060771b1 as of 2026-07-17T12:17:19.137Z:
<page url="https://app.notion.com/p/37d2efb5c25a80189c3bcdf9060771b1" icon="🚀">
<ancestor-path>
<parent-data-source url="collection://13812a88-bb2a-46eb-b04d-6fd6ba73d0b0" name="Ads Document Repository"/>
<ancestor-2-database url="https://app.notion.com/p/f4a2728133c5462b88ac077b5978349f" title=""/>
<ancestor-3-page url="https://app.notion.com/p/2cd2efb5c25a8008940ff3e268f129a7" title="Core Docs"/>
<ancestor-4-page url="https://app.notion.com/p/85b0d25cf3aa4539b54c17c9dc01028e" title="Ads Pods Hub"/>
<ancestor-5-page url="https://app.notion.com/p/0cad81cb2f78492388a3595a0316adf2" title=""/>
<ancestor-6-page url="https://app.notion.com/p/a96394514e1f4c0fb62240404f305d87" title=""/>
<ancestor-7-page url="https://app.notion.com/p/87ef2b2c0959404b9413fb206a5d4778" title="Pillars"/>
</ancestor-path>
<properties>
{"Created by":"user://1c0d872b-594c-8190-855b-0002a6389018","Created time":"2026-06-12T19:55:25.527Z","DRI(s)":["user://1c0d872b-594c-8190-855b-0002a6389018"],"Document Type":["Guidebook"],"Last edited time":"2026-07-17T12:17:19.137Z","Name":"Event Consumer and Job Handler Setup Guide","Slack":"","Source":"","Status":"Done","Workstream":"Ads Delivery","url":"https://app.notion.com/p/37d2efb5c25a80189c3bcdf9060771b1"}
</properties>
<iconMetadata>{"type":"emoji","emoji":"🚀"}</iconMetadata>
<content>
# Context

This guide focuses specifically on how to launch a new event consumer or job handler within <code>ads-server</code>, including the registration, deployment, and rollout steps required to get it running in production.

<p>
For more general guidance on implementing consumers, job handlers, background processing patterns, and service architecture, please refer to the broader engineering documentation: <mention url="https://app.notion.com/p/495285aa64fc46cd8317a91d5641288c">Async Work: Jobs, Events, & Tasks (Backfills?)</mention> 
</p>

# Backend code configuration

All new event consumers and job handlers must run in the primary region, <code>us-east-1</code>, unless there is an explicit reason and approval to do otherwise. Make sure the backend configuration targets <code>us-east-1</code> before launch.

## Module registration

Make sure the event consumer or job handler is registered in the appropriate module, and confirm that the module is installed in the primary region, <code>us-east-1</code>. Event consumers and job handlers should be registered in <code>AdsServerCommonModule</code> \[[GitHub](https://github.com/Faire/backend/blob/ebf664e0e83b522d71e8510ea44aafcd6862b6f9/ads-server/src/main/kotlin/com/faire/ads_server/AdsServerCommonModule.kt#L15)\] as part of the module set that is installed only when <code>isPrimary</code> is <code>true</code>. This ensures they run exclusively in the primary region (<code>us-east-1</code>) and prevents duplicate processing in secondary regions, and avoids running unnecessary consumer workloads in non-primary regions, reducing resource usage and operational overhead.

```kotlin
override fun configure() {
    install(AdsCommonModule)
    install(AdsLocalizationModule)
    install(AdsWireCacheModule)
    install(MigrationsModule())    
    install(AdsAuctionModule)
    // TODO: we should convert this to use the FunnelMetricModule to include the kinesis stream
    install(DatadogOnlyFunnelMetricModule)
    install(ActionScopedSearchRequestMetadataModule)
    install(AdsGsonTypeAdapterModule())
    if (isPrimaryRegion) {
        // SHOULD BE REGISTERED IN ON OF THE FOLLOWING MODULES
        install(AdsServerEntityChangeLogModule)
        install(AdsManagementModule(deployment, installRealInternalServices))
        install(AdsAuctionPricingModule)
        install(AdsBudgetPlanningModule(withFallbackBudgetPlanRowsJobHandler))
        install(MoneyModule)
        install(FinancialEventPublisherModule)
    }
}
```

## Multi-region configuration

### Event consumers

For all new event consumers, ensure <code>multiRegionStrategy</code> is set to <code>MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION</code> \[[GitHub](https://github.com/Faire/backend/blob/5c7da32ac04668afed9c7ea77e6cb46b3407f683/core/core-events/core-events-api/src/main/kotlin/com/faire/core/event/MultiRegionStrategy.kt#L41)\] This guarantees that events are consumed only in the primary region (<code>us-east-1</code>) and prevents duplicate processing across regions.

```kotlin
install(
    BatchEventConsumerModule.create<AdsPricingMergedEventConsumer>(
       multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
    ),
)
```

### Job handlers

For all new job handlers, ensure the execution strategy is set to <code>PRIMARY_REGION_WORKER_LEADER</code> \[[GitHub](https://github.com/Faire/backend/blob/889cbe81d1f98afdace2eae0245a179429862507/core/core-tasks/src/main/kotlin/com/faire/tasks/TaskExecutionStrategy.kt#L7)\]. This guarantees that jobs are executed only by the worker leader in the primary region (<code>us-east-1</code>), preventing duplicate execution across regions

```kotlin
install(
    TaskConfiguration
        .builder<AdsBudgetBalancingDailySegmentTask>()
        .at(TaskExecutionStrategy.PRIMARY_REGION_WORKER_LEADER)
        .withCronSchedule("0 22 * * *")
        .buildModule(),
)
```

## Monitoring

### Resource usage

Since <code>ads-server-worker</code> is currently a thin service, make sure resources are properly allocated and scaled when adding new consumers or job handlers. Validate expected CPU, memory, and throughput needs before launch to avoid under-provisioning the worker or introducing unnecessary resource overhead.

During gradual rollout, monitor resource consumption at each step, including CPU, memory, queue lag, job throughput, error rates, and retry volume. This helps confirm that <code>ads-server-worker</code> remains properly sized as new consumers or job handlers are enabled.

Use the following dashboards to monitor resource usage:

- APM Infrastructure \[[DataDog](https://app.datadoghq.com/apm/entity/service%3Aads-server-worker?dependencyMap.showNetworkMetrics=false&errors=qson%3A%28data%3A%28issueSort%3ATOTAL_COUNT%2CcodeGenFixStateFilter%3A%5BSTATE_COMPLETED%5D%29%2Cversion%3A%210%29&fromUser=false&graphType=flamegraph&groupMapByOperation=null&historicalData=true&infrastructure=qson%3A%28data%3A%28viewType%3Aresources%29%2Cversion%3A%211%29&operationName=kafka.consume&panels=qson%3A%28data%3A%28%29%2Cversion%3A%210%29&shouldShowLegend=true&spanKind=consumer&summary=qson%3A%28data%3A%28visible%3A%21t%2Cchanges%3A%28%29%2Cerrors%3A%28selected%3Acount%2CgroupBy%3A%5B%5D%29%2Chits%3A%28selected%3Acount%2CgroupBy%3A%5B%5D%29%2Clatency%3A%28selected%3Alatency%2Cslot%3A%28agg%3A95%29%2Cdistribution%3A%28isLogScale%3A%21f%29%2CshowTraceOutliers%3A%21t%2CgroupBy%3A%5B%5D%29%2Csublayer%3A%28slot%3A%28layers%3AserviceAndInferred%29%2Cselected%3Apercentage%29%2ClagMetrics%3A%28selectedMetric%3A%21s%2CselectedGroupBy%3A%21s%29%29%2Cversion%3A%211%29&traceQuery=&start=1781295843500&end=1781299443500&paused=false#infrastructure)\]
- JVM GS \[[DataDog](https://app.datadoghq.com/dashboard/sm2-7qn-dau/jvm-gc?fromUser=false&overlay=changes&overlay_category=apm&refresh_mode=paused&tpl_var_service%5B0%5D=ads-server-worker&from_ts=1781112240000&to_ts=1781115900000&live=false)\]

If you observe increased resource consumption during rollout, consider increasing the CPU and/or memory limits in the <code>platform-config</code> repo \[[GitHub](https://github.com/Faire/platform-configs/blob/1b921c28b920f34855153b48f6d63186b2aeac92/infra/terraform/discovery/ads-server/env.production.yaml)\] as appropriate. Example PR - \[[GitHub](https://github.com/Faire/platform-configs/pull/36189)\]

### Logs

Also monitor <code>ads-server-worker</code> logs \[[DataDog](https://app.datadoghq.com/logs?query=service%3Aads-server-worker&agg_m=count&agg_m_source=base&agg_t=count&cols=host%2Cservice&fromUser=true&messageDisplay=inline&refresh_mode=sliding&storage=flex_tier&stream_sort=desc&viz=stream&from_ts=1781301158015&to_ts=1781302058015&live=true)\] to identify any processing failures, unexpected exceptions, or elevated error rates during rollout.

### Event Consumers

<p>
For new event consumers, monitor the <b>Kafka Event Streaming</b> dashboard \[[DataDog](https://app.datadoghq.com/dashboard/haf-tpi-dj7/kafka-event-streaming?fromUser=false&refresh_mode=sliding&from_ts=1781214023528&to_ts=1781300423528&live=true)\] throughout rollout. Keep track of key metrics such as Records Produced \[[GitHub](https://app.datadoghq.com/dashboard/haf-tpi-dj7/kafka-event-streaming?fromUser=false&fullscreen_end_ts=1781300890640&fullscreen_paused=false&fullscreen_refresh_mode=sliding&fullscreen_section=overview&fullscreen_start_ts=1781214490640&fullscreen_widget=91169568999620&refresh_mode=sliding&from_ts=1781214023528&to_ts=1781300423528&live=true)\], Consumer Lag \[[DataDog](https://app.datadoghq.com/dashboard/haf-tpi-dj7/kafka-event-streaming?fromUser=false&fullscreen_end_ts=1781300517048&fullscreen_paused=false&fullscreen_refresh_mode=sliding&fullscreen_section=overview&fullscreen_start_ts=1781214117048&fullscreen_widget=2017409686999246&refresh_mode=sliding&from_ts=1781214023528&to_ts=1781300423528&live=true)\], Delay Since Arrival To Broker \[[DataDog](https://app.datadoghq.com/dashboard/haf-tpi-dj7/kafka-event-streaming?fromUser=false&fullscreen_end_ts=1781300493529&fullscreen_paused=false&fullscreen_refresh_mode=sliding&fullscreen_section=overview&fullscreen_start_ts=1781214093529&fullscreen_widget=6282473273729802&refresh_mode=sliding&from_ts=1781214023528&to_ts=1781300423528&live=true)\], Process Event Duration \[[DataDog](https://app.datadoghq.com/dashboard/haf-tpi-dj7/kafka-event-streaming?fromUser=false&fullscreen_end_ts=1781300801822&fullscreen_paused=false&fullscreen_refresh_mode=sliding&fullscreen_section=overview&fullscreen_start_ts=1781214401822&fullscreen_widget=2752304630458710&refresh_mode=sliding&from_ts=1781214023528&to_ts=1781300423528&live=true)\] to ensure the consumer is healthy and keeping up with incoming traffic. 
</p>

If <b>Consumer Lag</b> or <b>Delay Since Arrival To Broker</b> becomes elevated or exhibits sustained spikes during rollout, consider increasing <code>KAFKA_THREAD_POOL_SIZE</code> \[[GitHub](https://github.com/Faire/backend/blob/7fb0781d6d1f7463c5a0c9a45419244abcc21916/core/core-kafka/core-kafka-settings/src/settingsValues/kotlin/com/faire/kafka/KafkaEventSettingsConfigurationModule.kt#L147)\] to provide additional processing capacity. Example PR - \[[GitHub](https://github.com/Faire/backend/pull/247098)\]

<callout icon="💡" color="yellow_bg">
Increase <code>KAFKA_THREAD_POOL_SIZE</code> when the bottleneck is message processing capacity within the consumer.
</callout>

If<b> Consumer Lag</b> stays high or keeps growing consider increasing the number of Kafka partitions in <code>platform-config</code> repo \[[GitHub](https://github.com/Faire/platform-configs/blob/6e5249a9a548652fbd8064764efdd5178c54308e/infra/terraform/platform/confluent-kafka/env.production.yaml)\]. More partitions allow more consumers/threads to process messages in parallel. Example PR - \[[GitHub](https://github.com/Faire/platform-configs/pull/40911)\]

<callout icon="💡" color="yellow_bg">
Increase Kafka partitions when the bottleneck is the topic's ability to distribute work across multiple consumers in parallel.
</callout>

When scaling either consumers, threads, or partitions, don't forget to monitor resource allocation and utilization. Ensure sufficient CPU and memory are available to handle the additional workload, and adjust limits in <code>platform-config</code> if needed.

### Job handlers

For new job handlers, monitor the <b>SQS Job Queue</b> dashboard \[[DataDog](https://app.datadoghq.com/dashboard/uaw-9e2-9py/sqs-job-queue?fromUser=false&overlay=events&refresh_mode=sliding&tile_focus=6815612431923122&tpl_var_name%5B0%5D=ads-pricing-merged-reconciled-events&from_ts=1781287414403&to_ts=1781301814403&live=true)\] throughout the rollout. Pay close attention to <b>Jobs Incoming </b>\[[DataDog](https://app.datadoghq.com/dashboard/uaw-9e2-9py/sqs-job-queue?fromUser=true&fullscreen_end_ts=1781302125908&fullscreen_paused=false&fullscreen_refresh_mode=sliding&fullscreen_section=overview&fullscreen_start_ts=1781215725908&fullscreen_widget=342818222097549&overlay=events&refresh_mode=sliding&tpl_var_name%5B0%5D=ads-pricing-merged-reconciled-events&from_ts=1781215705692&to_ts=1781302105692&live=true)\], Age of Oldest Messages \[[DataDog](https://app.datadoghq.com/dashboard/uaw-9e2-9py/sqs-job-queue?fromUser=true&fullscreen_end_ts=1781302139501&fullscreen_paused=false&fullscreen_refresh_mode=sliding&fullscreen_section=overview&fullscreen_start_ts=1781215739501&fullscreen_widget=2293953616754549&overlay=events&refresh_mode=sliding&tpl_var_name%5B0%5D=ads-pricing-merged-reconciled-events&from_ts=1781215705692&to_ts=1781302105692&live=true)\], and Jobs Duration \[[DataDog](https://app.datadoghq.com/dashboard/uaw-9e2-9py/sqs-job-queue?fromUser=true&fullscreen_end_ts=1781302285147&fullscreen_paused=false&fullscreen_refresh_mode=sliding&fullscreen_section=overview&fullscreen_start_ts=1781215885147&fullscreen_widget=6563961706901162&overlay=events&refresh_mode=sliding&tpl_var_name%5B0%5D=ads-pricing-merged-reconciled-events&from_ts=1781215705692&to_ts=1781302105692&live=true)\] to ensure the handler is keeping up with incoming workload and processing jobs as expected.

If queue depth, oldest message age, or job processing latency becomes elevated during rollout, consider increasing <code>JOBS_WORKER_POOL_SIZE</code> \[[GitHub](https://github.com/Faire/backend/blob/242f25e088cf6ce5505d0769660eb215739c81be/core/core-env/src/main/kotlin/com/faire/core/env/CoreConfigKey.kt#L288)\] to provide additional processing capacity. Example PR - \[[GitHub](https://github.com/Faire/platform-configs/pull/16809)\]

After increasing <code>JOBS_WORKER_POOL_SIZE</code>, monitor <code>ads-server-worker</code> resource usage closely, especially CPU, memory, error rates, and job latency, to ensure the service remains properly allocated and stable.

<callout icon="💡" color="yellow_bg">
Whenever scaling consumers, job handlers, thread pools, worker pools, or Kafka partitions, make sure to closely monitor resource utilization.
</callout>

<p />

<p />

<h1>
<p> </p>
</h1>

<p>  </p>

<p />
</content>
</page>

<parent-data-source-schema url="collection://13812a88-bb2a-46eb-b04d-6fd6ba73d0b0">
The SQLite table definition for this page's parent data source. Use these column names and option values to set this page's properties, create sibling pages, or query the data source.
Rows mode can also query it: it takes structured filters and sorts, returns up to 100 rows, and keeps mentions, links, and formatting in property values.
These columns are read-only, so don't set them: "Last edited time", "Created time", "Created by".
Some columns or options are omitted. Fetch collection://13812a88-bb2a-46eb-b04d-6fd6ba73d0b0 for the full schema.
<sqlite-table>
CREATE TABLE IF NOT EXISTS "collection://13812a88-bb2a-46eb-b04d-6fd6ba73d0b0" (
	url TEXT UNIQUE,
	createdTime TEXT, -- ISO-8601 datetime string, automatically set. This is the canonical time for when the page was created.
	"Reviewers" TEXT, -- JSON array of zero or more user URLs
	"Collaborator(s)" TEXT, -- JSON array of zero or more user URLs
	"Last edited time" TEXT NOT NULL, -- ISO-8601 datetime string, automatically set. This is the canonical time for when the page was last edited.
	"Document Type" TEXT, -- JSON array with zero or more of ["Meeting notes", "Data Design Doc", "Data", "Research", "Analysis", "Process", "Planning", "Program design", "Product", "Eng Design Doc", "Eng", "Data+Eng", "GTM", "Oncall", "Guidebook", "OOO", "Internal Incident", "Strategy", "Master doc", "1-Pager"]
	"Slack" TEXT,
	"Workstream" TEXT, -- one of ["Ads Delivery", "Ads Foundation", "Ads Manager", "Program Planning and Execution", "Across workstreams", "Uncategorized", "pricing", "bidding", "Advertiser Growth", "data", "Ads Bidding", "Ads Supply", "ads"]
	"Created time" TEXT NOT NULL, -- ISO-8601 datetime string, automatically set. This is the canonical time for when the page was created.
	"Status" TEXT, -- one of ["Not started", "In progress", "Done"] Default: "Not started".
	"Created by" TEXT,
	"Name" TEXT,
	"Priority" TEXT, -- one of ["P0", "P1", "P2", "P3"]
	"DRI(s)" TEXT, -- JSON array of zero or more user URLs
	"Stage" TEXT, -- one of ["Rejected", "Abandoned", "Approved", "Ready for Review", "Draft", "Pending Audit", "Changes requested"]
	"Source" TEXT
)
</sqlite-table>
</parent-data-source-schema>
