package com.faire.settings

import com.faire.proto.settings.AudienceCriteria.ServiceGroupCriteria.ContainerType.WEB
import com.faire.proto.settings.AudienceCriteria.ServiceGroupRegion.EU_CENTRAL_1
import com.faire.proto.settings.AudienceCriteria.ServiceGroupRegion.US_EAST_1
import com.faire.settings.configuration.SettingConfigurationModule
import org.joda.time.Duration

private val LAYOUT_QUEUE_CONSUMER_COUNTS = mapOf(
    "category-page-layout-calculator-refresh" to 10,
    "home-page-layout-calculator-refresh" to 5,
)

internal object JobSettingConfigurationModule : SettingConfigurationModule(JobSettings) {
    override fun configureValues() {
        setting(JobSettings.CONSUMER_COUNT_FOR_QUEUE_OVERRIDE) {
            production {
                segments {
                    serviceAudience(
                        audienceName = "backend",
                        services = services("backend"),
                        containerTypes = allContainerTypes(),
                        regions = regions(US_EAST_1),
                    ) {
                        directValue {
                            mapOf(
                                "bump-parent-entity-version" to 40,
                                "calculate-product-listing-issues" to 10,
                                "faire-direct-outgoing-email" to 100,
                                "interactive-outgoing-email" to 15,
                                // Scaled up for Faire Summer Market volume
                                "order-review-v2" to 50,
                                // Scaled down 25% from the in-code default of 120
                                // FIN-1849: fix-payout-job-queries-causing-backend-worker-ooms
                                "payout-brand-order" to 90,
                                "transactional-outgoing-email" to 40,
                                "write-crm-customer-note-to-dynamo" to 50,
                                "clean-up-image-offload" to 20,
                                "wire-cache-refresh" to 100,
                                "publish-event" to 120,
                                "retailer-savings-recompute" to 15,
                                "import-product-videos" to 4,
                                "insider-record-coverage-changes" to 3,
                            )
                        }
                    }

                    serviceAudience(
                        audienceName = "carts",
                        services = services("carts"),
                        containerTypes = allContainerTypes(),
                        regions = regions(US_EAST_1),
                    ) {
                        directValue {
                            mapOf(
                                "system-compute-brand-cart-details" to 6,
                            )
                        }
                    }

                    serviceAudience(
                        audienceName = "catalogs",
                        services = services("catalogs"),
                        containerTypes = allContainerTypes(),
                        regions = regions(US_EAST_1),
                    ) {
                        directValue {
                            mapOf(
                                // Scaled up from the in-code default of 1 for the Book-Adult LLM
                                // fallback backfill warm-up (~750 jobs/hour).
                                "book-adult-llm-fallback" to 3,
                            )
                        }
                    }

                    serviceAudience(
                        audienceName = "crm",
                        services = services("crm"),
                        containerTypes = allContainerTypes(),
                        regions = regions(US_EAST_1),
                    ) {
                        directValue {
                            mapOf(
                                "crm-bulk-whois-lookup" to 10,
                                "maybe-refresh-retailer-fields" to 15,
                                "refresh-retailer-fields" to 80,
                            )
                        }
                    }

                    serviceAudience(
                        audienceName = "search",
                        services = services("search"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue {
                            mapOf(
                                // Note this queue name is constructed; search for "elasticsearch-index-products-jobs" instead.
                                "elasticsearch-index-products-jobs-regular-prty" to 60,
                                // Scale up from the in-code default of 40 to keep up with elevated publish volume.
                                "refresh-document-store-regular-prty" to 140,
                                "refresh-document-store-low-prty" to 80,
                                // Scale up from the in-code default of 160 to keep up with elevated publish volume.
                                "nux-features-compute-jobs" to 240,
                                "elasticsearch-index-products-jobs-regular-dbnc" to 110,
                            )
                        }
                    }

                    // EU runs the inactive homepage refresh with fewer consumers to spread the work out
                    // and reduce the load spike. Must be declared before the all-regions layout segment
                    // since segments are matched in order and an all-regions segment also matches EU.
                    serviceAudience(
                        audienceName = "layout EU",
                        services = services("layout"),
                        containerTypes = allContainerTypes(),
                        regions = regions(EU_CENTRAL_1),
                    ) {
                        directValue {
                            LAYOUT_QUEUE_CONSUMER_COUNTS + mapOf(
                                "home-page-layout-calculator-inactive" to 2,
                                "wire-cache-refresh" to 100,
                            )
                        }
                    }

                    serviceAudience(
                        audienceName = "layout",
                        services = services("layout"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue {
                            LAYOUT_QUEUE_CONSUMER_COUNTS + ("wire-cache-refresh" to 100)
                        }
                    }

                    serviceAudience(
                        audienceName = "inference",
                        services = services("inference"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue {
                            mapOf(
                                "request-replays" to 50,
                                "update-scylla-db-feature-store" to 40,
                            )
                        }
                    }

                    serviceAudience(
                        audienceName = "translator",
                        services = services("translator"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue { mapOf() }
                    }

                    serviceAudience(
                        audienceName = "retailers",
                        services = services("retailers"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue {
                            mapOf(
                                "insider-retailer-model-input-update" to 45,
                                "insider-location-model-input-update" to 35,
                                "insider-retailer-fut-model-input-update" to 45,
                                "insider-location-fut-model-input-update" to 35,
                            )
                        }
                    }

                    serviceAudience(
                        audienceName = "shop-integration",
                        services = services("shop-integration"),
                        containerTypes = allContainerTypes(),
                        regions = regions(US_EAST_1),
                    ) {
                        directValue {
                            mapOf(
                                "pos-product-events" to 25,
                                "update-retailer-pos-product-option-inventory" to 15,
                                "square-catalog-item-puller-job" to 10,
                                "create-faire-brand-product-job" to 10,
                            )
                        }
                    }

                    default { directValue { mapOf() } }
                }
            }

            staging {
                segments {
                    serviceAudience(
                        audienceName = "search",
                        services = services("search"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue {
                            // Match production: the in-code defaults of 40/70 cannot keep up with staging2's
                            // product indexing volume and produce multi-minute backlogs.
                            mapOf(
                                "refresh-document-store-regular-prty" to 140,
                                "refresh-document-store-low-prty" to 80,
                                "elasticsearch-index-products-jobs-regular-dbnc" to 110,
                                // Scale up from the in-code default of 5 so indexing retries drain promptly
                                // during the weekend wipe re-seed
                                "elasticsearch-indexing-failure-retry" to 40,
                            )
                        }
                    }

                    default { directValue { mapOf() } }
                }
            }
        }

        setting(JobSettings.FORCE_JOB_LEASING) {
            productionAndStaging {
                segments {
                    serviceAudience(
                        audienceName = "enabled in US",
                        services = services("backend", "search", "shop-integration", "translator"),
                        containerTypes = allContainerTypes(),
                        regions = regions(US_EAST_1),
                    ) {
                        directValue { true }
                    }

                    default { directValue { false } }
                }
            }
        }

        setting(JobSettings.DISABLED_JOB_CONSUMERS) {
            productionAndStaging { singleValue { listOf() } }
        }

        setting(JobSettings.DISABLED_JOB_IDS) {
            productionAndStaging { singleValue { listOf() } }
        }

        setting(JobSettings.DISABLE_ALL_JOB_CONSUMERS) {
            productionAndStaging { singleValue { false } }
        }

        setting(JobSettings.HIGH_PRIORITY_JOB_CONSUMERS) {
            production {
                segments {
                    serviceAudience(
                        audienceName = "enabled in US",
                        services = services("backend"),
                        containerTypes = allContainerTypes(),
                        regions = regions(US_EAST_1),
                    ) {
                        directValue {
                            setOf(
                                "priority-create-outgoing-email",
                                "priority-outgoing-email",
                            )
                        }
                    }

                    serviceAudience(
                        audienceName = "ai-tools",
                        services = services("ai-tools"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue {
                            setOf(
                                "run-flare-app-high-priority",
                            )
                        }
                    }

                    default { directValue { setOf() } }
                }
            }

            staging {
                segments {
                    serviceAudience(
                        audienceName = "enabled in US",
                        services = services("backend"),
                        containerTypes = allContainerTypes(),
                        regions = regions(US_EAST_1),
                    ) {
                        directValue {
                            setOf(
                                "priority-create-outgoing-email",
                                "priority-outgoing-email",
                            )
                        }
                    }

                    serviceAudience(
                        audienceName = "ai-tools",
                        services = services("ai-tools"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue {
                            setOf(
                                "run-flare-app-high-priority",
                            )
                        }
                    }

                    default { directValue { setOf() } }
                }
            }
        }

        setting(JobSettings.CHECK_JOB_REPLICA_TICKETS) {
            productionAndStaging {
                segments {
                    serviceAudience(
                        audienceName = "enabled in US",
                        services = services("backend"),
                        containerTypes = allContainerTypes(),
                        regions = regions(US_EAST_1),
                    ) {
                        directValue { true }
                    }

                    default { directValue { false } }
                }
            }
        }

        setting(JobSettings.LEASED_JOBS) {
            productionAndStaging {
                segments {
                    serviceAudience(
                        audienceName = "inference",
                        services = services("inference"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue {
                            setOf(
                                // This is from core, and we aren't ready to turn on leasing for it everywhere.
                                "kinesis-event-retry",
                                "request-replays",
                            )
                        }
                    }

                    serviceAudience(
                        audienceName = "layout",
                        services = services("layout"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue {
                            setOf(
                                "wire-cache-refresh",
                            )
                        }
                    }

                    default { directValue { setOf() } }
                }
            }
        }

        setting(JobSettings.LEASED_JOB_POOL_SCALE_PERCENT) {
            productionAndStaging { singleValue { 100 } }
            staging2 { singleValue { 50 } }
            prerelease { singleValue { 50 } }
        }

        setting(JobSettings.MAX_DELAY_TO_SEND_TO_DELAYER_SECONDS) {
            productionAndStaging { singleValue { Duration.standardDays(365).standardSeconds } }
        }

        setting(JobSettings.TICKETED_JOBS_DELETION_ATTEMPTS) {
            staging { singleValue { 3 } }
            production { singleValue { 2 } }
        }

        setting(JobSettings.JOB_EXECUTION_TIMEOUT_SECONDS) {
            productionAndStaging { singleValue { 3600 } }
        }

        setting(JobSettings.JOB_EXECUTION_TIMEOUT_SECONDS_FOR_QUEUE_OVERRIDE) {
            val retailerPosSetupQueueTimeoutSeconds = 7200L // 2h
            production {
                singleValue {
                    mapOf(
                        "retailer-pos-setup" to retailerPosSetupQueueTimeoutSeconds,
                    )
                }
            }
            staging {
                singleValue {
                    mapOf(
                        "retailer-pos-setup" to retailerPosSetupQueueTimeoutSeconds,
                    )
                }
            }
        }

        setting(JobSettings.SQS_PUBLISH_MAX_PARALLEL_BATCHES) {
            productionAndStaging {
                segments {
                    serviceAudience(
                        audienceName = "catalogs web",
                        services = services("catalogs"),
                        containerTypes = containerTypes(WEB),
                        regions = allRegions(),
                    ) {
                        directValue { 8 }
                    }

                    default { directValue { 1 } }
                }
            }
        }
    }
}
