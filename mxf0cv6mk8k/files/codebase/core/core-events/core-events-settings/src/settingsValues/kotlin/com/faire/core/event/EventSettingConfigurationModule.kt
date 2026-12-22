package com.faire.core.event

import com.faire.proto.settings.AudienceCriteria
import com.faire.settings.configuration.SettingConfigurationModule

internal object EventSettingConfigurationModule : SettingConfigurationModule(EventSettings) {
    override fun configureValues() {
        // Enabled across all staging pods to bake; production rolls out per service (by pod) via serviceAudience.
        setting(EventSettings.PUBLISH_COMMITTED_ENTITY_VERSION) {
            staging { singleValue { true } }
            production {
                segments {
                    serviceAudience(
                        audienceName = "catalogs",
                        services = services("catalogs"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue = true
                    }

                    default {
                        directValue = false
                    }
                }
            }
        }

        setting(EventSettings.ENABLE_DELAYING_OTHER_REGION_EVENT_CONSUMPTION) {
            staging {
                segments {
                    serviceAudience(
                        audienceName = "enabled",
                        services = allServices(),
                        containerTypes = allContainerTypes(),
                        regions = regions(AudienceCriteria.ServiceGroupRegion.EU_CENTRAL_1),
                    ) {
                        directValue = true
                    }

                    default {
                        directValue = false
                    }
                }
            }
            production {
                segments {
                    serviceAudience(
                        audienceName = "enabled",
                        services = allServices(),
                        containerTypes = allContainerTypes(),
                        regions = regions(AudienceCriteria.ServiceGroupRegion.EU_CENTRAL_1),
                    ) {
                        directValue = true
                    }

                    default {
                        directValue = false
                    }
                }
            }
        }

        setting(EventSettings.MINIMUM_DELAY_SINCE_DISPATCHED_TIME_FOR_OTHER_REGION_EVENTS_MILLIS) {
            staging { singleValue { 5_000L } }
            production { singleValue { 5_000L } }
        }

        setting(EventSettings.THROW_ON_REPLICATED_ENTITY_WRITE) {
            productionAndStaging {
                singleValue { true }
            }
        }

        setting(EventSettings.ENABLE_BACKFILL_CHUNK_SPLIT) {
            staging { singleValue { true } }
            production {
                segments {
                    serviceAudience(
                        audienceName = "enabled",
                        services = services(
                            "ads-server",
                            "brands",
                            "catalogs",
                            "category-tree",
                            "comms-planner",
                            "crm",
                            "email-sender",
                            "inference",
                            "messenger",
                            "payments",
                            "retailers",
                            "sessions",
                            "shipping",
                            "shop-integration",
                        ),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue = true
                    }

                    default {
                        directValue = false
                    }
                }
            }
        }

        setting(EventSettings.BACKFILL_CHUNK_SPLIT_EXCLUDED_STREAMS) {
            staging { singleValue { setOf() } }
            production {
                segments {
                    serviceAudience(
                        audienceName = "crm",
                        services = services("crm"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue = setOf(
                            "brand-orders",
                        )
                    }

                    serviceAudience(
                        audienceName = "inference-eu-central-1",
                        services = services("inference"),
                        containerTypes = allContainerTypes(),
                        regions = regions(AudienceCriteria.ServiceGroupRegion.EU_CENTRAL_1),
                    ) {
                        directValue = setOf(
                            "brands",
                            "products",
                        )
                    }

                    serviceAudience(
                        audienceName = "retailers-eu-central-1",
                        services = services("retailers"),
                        containerTypes = allContainerTypes(),
                        regions = regions(AudienceCriteria.ServiceGroupRegion.EU_CENTRAL_1),
                    ) {
                        directValue = setOf(
                            "brand-orders",
                        )
                    }

                    default {
                        directValue = setOf()
                    }
                }
            }
        }

        setting(EventSettings.BACKFILL_SPLIT_MAX_CALLS_PER_CHUNK) {
            productionAndStaging { singleValue { 5 } }
        }

        setting(EventSettings.SPLIT_BACKFILL_EVENTS_INTO_SEPARATE_CHUNK) {
            productionAndStaging {
                segments {
                    serviceAudience(
                        audienceName = "backend",
                        services = services("backend"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue = setOf(
                            "brand-customers",
                            "brand-orders",
                            "brand-relationships",
                        )
                    }

                    serviceAudience(
                        audienceName = "catalogs",
                        services = services("catalogs"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue = setOf(
                            "translator-machine-translation-completions",
                        )
                    }

                    serviceAudience(
                        audienceName = "category-tree",
                        services = services("category-tree"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue = setOf(
                            "brand-orders",
                            "brand-relationships",
                        )
                    }

                    serviceAudience(
                        audienceName = "crm",
                        services = services("crm"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue = setOf(
                            "brand-customer-email-deliverability-updates",
                        )
                    }

                    serviceAudience(
                        audienceName = "layout",
                        services = services("layout"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue = setOf(
                            "inventory-available-changes",
                            "offers",
                            "order-snapshots",
                            "retailer-brand-insights",
                        )
                    }

                    serviceAudience(
                        audienceName = "messenger",
                        services = services("messenger"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue = setOf(
                            "brand-customers",
                        )
                    }

                    serviceAudience(
                        audienceName = "retailers",
                        services = services("retailers"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue = setOf(
                            "brand-customers",
                            "brand-relationships",
                            "offers",
                        )
                    }

                    serviceAudience(
                        audienceName = "shipping",
                        services = services("shipping"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue = setOf(
                            "brand-orders",
                        )
                    }

                    serviceAudience(
                        audienceName = "shop-integration",
                        services = services("shop-integration"),
                        containerTypes = allContainerTypes(),
                        regions = allRegions(),
                    ) {
                        directValue = setOf(
                            "offers",
                        )
                    }

                    default {
                        directValue = setOf()
                    }
                }
            }
        }

        setting(EventSettings.BACKFILL_SPLIT_SHADOW_METRICS_ENABLED) {
            productionAndStaging {
                singleValue { true }
            }
        }
    }
}
