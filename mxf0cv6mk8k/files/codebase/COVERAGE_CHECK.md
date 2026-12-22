# Document Coverage Cross-Check Report

Checked against: `_docs/project-context-and-references.md`
Generated: 2026-12-22T20:12:37.218Z

## Summary

| Category | Checked | Passed | Missing / External-Only |
| --- | --- | --- | --- |
| GitHub repo links (`backend`, `platform-configs`, `datascience`) | 102 | 102 | 0 |
| Backend directory file counts vs `git ls-files` (incl. 10 symlinks) | 15 | 15 | 0 |
| Byte-for-byte spot check | 5 | 5 | 0 |
| Open PR stacks (M1.1 6 PRs + M1.3 #334352) | 7 | 7 | 0 |
| Notion pages | 7 | 7 | 0 |
| Linear project + tickets | 16 | 16 | 0 |
| Slack alignment threads | 2 | 2 | 0 |
| External-only (explicitly documented) | 2 groups | — | Cursor cloud store (9 docs) + Datadog UI JSON (4 dashboards) |

## 1. GitHub Code Links (102/102 matched)

| Repo | Referenced Path | Status | Notes |
| --- | --- | --- | --- |
| `backend` | `.cursor/rules/generated/standards/replicating_data_across_services.mdc` | OK |  |
| `backend` | `.cursor/rules/generated/standards/hibernate_best_practices.mdc` | OK |  |
| `backend` | `.cursor/rules/generated/standards/migrations.mdc` | OK |  |
| `backend` | `shipping/shipping-settings/src/main/kotlin/com/faire/settings/FulfillmentSetting.kt` | OK |  |
| `backend` | `shipping/shipping-settings/src/settingsValues/kotlin/com/faire/settings/FulfillmentSettingConfigurationModule.kt` | OK |  |
| `backend` | `shop-integration/shop-integration-brands-shopify/src/main/kotlin/com/faire/shop_integration/faire/brand/ProductEventConsumer.kt` | OK |  |
| `backend` | `shop-integration/shop-integration-brands-shopify/src/main/kotlin/com/faire/shop_integration/faire/brand/FaireBrandProductOptionEventConsumer.kt` | OK |  |
| `backend` | `shop-integration/shop-integration-brands-shopify/src/main/kotlin/com/faire/shop_integration/faire/brand/ProductOptionEventConsumer.kt` | OK |  |
| `backend` | `shop-integration/shop-integration-brands-shopify/src/main/kotlin/com/faire/shop_integration/faire/brand/FaireBrandProductOptionPriceSynchronizer.kt` | OK |  |
| `backend` | `shop-integration/shop-integration-brands-shopify/src/main/kotlin/com/faire/shop_integration/link/brand/BrandActiveShopifyIntegrationCache.kt` | OK |  |
| `backend` | `shop-integration/shop-integration-brands-shopify/src/main/kotlin/com/faire/shop_integration/faire/brand/replication/EnsureProductReplicationToShopIntegrationService.kt` | OK |  |
| `backend` | `shop-integration/shop-integration-brands-shopify/src/main/kotlin/com/faire/shop_integration/faire/brand/FaireBrandModule.kt` | OK |  |
| `backend` | `layout/src/main/kotlin/com/faire/layout/replication/ProductEventConsumer.kt` | OK |  |
| `backend` | `layout/src/main/kotlin/com/faire/layout/replication/ProductOptionEventConsumer.kt` | OK |  |
| `backend` | `layout/src/main/kotlin/com/faire/layout/replication/LayoutReplicationModule.kt` | OK |  |
| `backend` | `layout/src/main/kotlin/com/faire/layout/persistence/DbProduct.kt` | OK |  |
| `backend` | `layout/src/main/kotlin/com/faire/layout/persistence/DbProductOption.kt` | OK |  |
| `backend` | `carts/src/main/kotlin/com/faire/carts/replication/ProductEventConsumer.kt` | OK |  |
| `backend` | `carts/src/main/kotlin/com/faire/carts/replication/ProductOptionEventConsumer.kt` | OK |  |
| `backend` | `carts/src/main/kotlin/com/faire/carts/replication/CartsReplicationModule.kt` | OK |  |
| `backend` | `carts/src/main/kotlin/com/faire/carts/replication/EnsureProductReplicationToCartsService.kt` | OK |  |
| `backend` | `carts/src/main/kotlin/com/faire/carts/persistence/DbProduct.kt` | OK |  |
| `backend` | `carts/src/main/kotlin/com/faire/carts/persistence/DbProductOption.kt` | OK |  |
| `backend` | `backend/backend-products/backend-products-persistence/src/main/kotlin/com/faire/product/fulfillment/BackendProductOptionFulfillmentPreferencesEventConsumer.kt` | OK |  |
| `backend` | `backend/backend-products/src/main/kotlin/com/faire/product/BackendProductEventConsumer.kt` | OK |  |
| `backend` | `backend/backend-products/src/main/kotlin/com/faire/product/BackendProductOptionEventConsumer.kt` | OK |  |
| `backend` | `backend/backend-products/backend-products-persistence/src/componentTest/kotlin/com/faire/product/fulfillment/BackendProductOptionFulfillmentPreferencesEventConsumerTest.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/shipments/event_consumers/ShippingInventoryLocationBatchReplicatedEntityEventConsumer.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/shipping/persistence/entities/DbShippingInventoryLocation.kt` | OK |  |
| `backend` | `shipping/src/main/resources/db/migration/com/faire/shipping/v202610271200__inventory_locations.sqm` | OK |  |
| `backend` | `shipping/src/componentTest/kotlin/com/faire/shipments/event_consumers/ShippingInventoryLocationBatchReplicatedEntityEventConsumerTest.kt` | OK |  |
| `backend` | `shipping/src/main/resources/db/migration/com/faire/shipping/v202612030232__products.sqm` | OK |  |
| `backend` | `shipping/src/main/resources/db/migration/com/faire/shipping/v202612030233__product_options.sqm` | OK |  |
| `backend` | `shipping/src/main/resources/db/migration/com/faire/shipping/v202612030234__product_option_fulfillment_preferences.sqm` | OK |  |
| `backend` | `shipping/src/main/resources/db/migration/com/faire/shipping/v202612030235__product_option_fulfillment_barcodes.sqm` | OK |  |
| `backend` | `shipping/src/main/resources/db/migration/com/faire/shipping/v202612030236__product_option_variations.sqm` | OK |  |
| `backend` | `shipping/src/main/resources/db/migration/com/faire/shipping/v202612030238__product_option_prices.sqm` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/shipping/fulfillment/persistence/cache/FbfBrandReplicationCache.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/shipping/fulfillment/persistence/cache/FbfBrandReplicationCacheHibernateListener.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/shipping/fulfillment/persistence/entities/DbFulfillmentCredentials.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/shipping/fulfillment/persistence/queries/FulfillmentCredentialsQueries.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/shipping/persistence/DbShippingProduct.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/shipping/persistence/ShippingProductReplicationEntitiesModule.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/shipping/persistence/crdb/ShippingCatalogsEntitiesModule.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/shipping/fulfillment/service/shipbob/ShipbobOnboardingService.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/fulfillment/events/ProductEventConsumer.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/fulfillment/events/ProductOptionEventConsumer.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/fulfillment/events/ProductOptionFulfillmentPreferencesEventConsumer.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/shipping/fulfillment/service/FulfillmentProductService.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/shipping/fulfillment/service/shipbob/ShipbobProductClient.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/fulfillment/jobs/FulfillmentEnqueuePushProductsJobHandler.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/fulfillment/jobs/FulfillmentPushProductsJobHandler.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/fulfillment/jobs/FulfillmentResyncBrandProductsJobHandler.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/shipping/fulfillment/service/FulfillmentSyncCatalogProductsFetcher.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/fulfillment/jobs/FulfillmentSyncProductPrepacksJobHandler.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/shipping/fulfillment/service/FulfillmentSyncOptionStateFetcher.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/fulfillment/jobs/FulfillmentSyncBrandCaseMeasurementsJobHandler.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/fulfillment/jobs/FulfillmentUpdateProductCaseMeasurementsJobHandler.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/shipping/fulfillment/service/FulfillmentRequestService.kt` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/shipping/fulfillment/service/FulfillmentInboundShipmentSubmitter.kt` | OK |  |
| `backend` | `core/core-events/src/main/kotlin/com/faire/core/event/BatchReplicatedEntityEventConsumer.kt` | OK |  |
| `backend` | `core/core-events/core-events-api/src/main/kotlin/com/faire/core/event/BatchEventConsumerModule.kt` | OK |  |
| `backend` | `core/core-events/src/main/kotlin/com/faire/core/event/PublishableEntityBackfill.kt` | OK |  |
| `backend` | `core/core-events/src/main/kotlin/com/faire/core/event/ExposedPublishableEntityBackfill.kt` | OK |  |
| `backend` | `core/core-events/src/main/kotlin/com/faire/core/event/PublishableEntityEventSubmitter.kt` | OK |  |
| `backend` | `core/core-events/src/main/kotlin/com/faire/core/event/EventBackfillDirectEventPublisher.kt` | OK |  |
| `backend` | `core/core-events/src/main/kotlin/com/faire/core/event/RealEventBackfillClientFactory.kt` | OK |  |
| `backend` | `misk-core/src/main/kotlin/com/faire/misk/event/EventBackfillAction.kt` | OK |  |
| `backend` | `catalogs/catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/entities/DbCatalogProduct.kt` | OK |  |
| `backend` | `catalogs/catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/entities/DbCatalogProductOption.kt` | OK |  |
| `backend` | `catalogs/catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/fulfillment/entities/DbCatalogProductOptionFulfillmentPreferences.kt` | OK |  |
| `backend` | `catalogs/src/main/kotlin/com/faire/catalogs/events/CatalogsEventsModule.kt` | OK |  |
| `backend` | `catalogs/src/main/kotlin/com/faire/catalogs/products/BaseEnsureProductReplicationService.kt` | OK |  |
| `platform-configs` | `infra/terraform/modules/datadog_service_monitors/monitors_worker.tf` | OK |  |
| `backend` | `core/core-events/src/main/kotlin/com/faire/core/event/EventConsumptionMetricsDirector.kt` | OK |  |
| `backend` | `core/core-jobs/src/main/kotlin/com/faire/core/jobqueue/DebouncedJobCountMetric.kt` | OK |  |
| `platform-configs` | `infra/terraform/sox/value/shipping/cockroachdb.tf` | OK |  |
| `platform-configs` | `infra/terraform/platform/datadog-monitors/datastores/monitors_cockroachdb.tf` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/vendor/shipbob/push/ShipbobShipmentPushMetrics.kt` | OK (path diff in local checkout) | Doc path differs from checkout; present at `shipping/src/main/kotlin/com/faire/shipping/fulfillment/service/shipbob/ShipbobShipmentPushMetrics.kt` |
| `platform-configs` | `infra/terraform/sox/value/shipping/configs/production/configvars.yaml` | OK |  |
| `platform-configs` | `infra/terraform/value/datadog-monitors/shipping` | OK |  |
| `platform-configs` | `infra/terraform/value/datadog-monitors/shipping/monitors.tf` | OK |  |
| `platform-configs` | `infra/terraform/value/datadog-monitors/shipping/main.tf` | OK |  |
| `platform-configs` | `infra/terraform/platform/datadog-metric-tags` | OK |  |
| `platform-configs` | `.agents/skills/datadog-metric-terraform/SKILL.md` | OK |  |
| `platform-configs` | `infra/terraform/sox/data_engineering/datalake-fivetran/files/tables/cockroachdb/shipping.yaml` | OK (path diff in local checkout) | Doc path differs from checkout; present at `_repos/platform-configs/infra/terraform/data_engineering/datalake-fivetran/files/tables/cockroachdb/shipping.yaml` |
| `platform-configs` | `infra/terraform/sox/data_engineering/datalake-fivetran/files/tables/cockroachdb/carts.yaml` | OK (path diff in local checkout) | Doc path differs from checkout; present at `_repos/platform-configs/infra/terraform/data_engineering/datalake-fivetran/files/tables/cockroachdb/carts.yaml` |
| `platform-configs` | `infra/terraform/sox/data_engineering/datalake-fivetran/files/tables/cockroachdb/catalogs.yaml` | OK (path diff in local checkout) | Doc path differs from checkout; present at `_repos/platform-configs/infra/terraform/data_engineering/datalake-fivetran/files/tables/cockroachdb/catalogs.yaml` |
| `datascience` | `pipelines/dags/shipping_service_migration` | OK |  |
| `datascience` | `pipelines/dags/shipping_service_migration/README.md` | OK |  |
| `datascience` | `pipelines/dags/shipping_service_migration/tables_config.yaml` | OK |  |
| `datascience` | `pipelines/dags/value/ingest/shipbob` | OK |  |
| `datascience` | `airflow/dags/value/docs/reference/shipbob-schema.md` | OK |  |
| `datascience` | `pipelines/dags/value/core` | OK |  |
| `datascience` | `pipelines/dags/codeless_etl/proj_fulfilled_by_faire` | OK |  |
| `platform-configs` | `infra/terraform/brand/catalogs/app.tf` | OK |  |
| `platform-configs` | `infra/terraform/modules/faire_app_instance/linkerd.tf` | OK |  |
| `platform-configs` | `infra/terraform/sox/value/shipping/app.tf` | OK |  |
| `platform-configs` | `infra/terraform/sox/value/shipping` | OK |  |
| `backend` | `shipping/shipping-settings` | OK |  |
| `backend` | `shipping/src/main/kotlin/com/faire/fulfillment/backfills` | OK |  |
| `backend` | `shipping/.agents/skills` | OK |  |

## 2. PR Stacks (7/7)

- `m1.1/pr-339344`: OK (`pr.md` 5320B, `diff.patch` 15829B, 7 full files)
- `m1.1/pr-339350`: OK (`pr.md` 5553B, `diff.patch` 46118B, 12 full files)
- `m1.1/pr-339354`: OK (`pr.md` 5156B, `diff.patch` 36513B, 7 full files)
- `m1.1/pr-339372`: OK (`pr.md` 5214B, `diff.patch` 29011B, 9 full files)
- `m1.1/pr-339377`: OK (`pr.md` 4025B, `diff.patch` 562B, 1 full files)
- `m1.1/pr-339384`: OK (`pr.md` 5364B, `diff.patch` 32195B, 10 full files)
- `m1.3/pr-334352`: OK (`pr.md` 25131B, `diff.patch` 31214B, 6 full files)

## 3. Notion Pages (7/7)

- Main Eng Design Doc (`41b2efb5c25a80488abde1cd324b012c`): OK (122276 bytes)
- M1.1 Design Sketch (`4312efb5c25a80669745eee868634206`): OK (25881 bytes)
- Handoff Page (`43e2efb5c25a8038ae56de81b3ac5c8a`): OK (10694 bytes)
- ShipBob Hub (`7783759acba14b98bb9276623e86108c`): OK (2335 bytes)
- FBF Datadog Monitoring Guide (`31a2efb5c25a80d2ab03cc12079b249c`): OK (38992 bytes)
- Event Consumer & Job Handler Setup Guide (`37d2efb5c25a80189c3bcdf9060771b1`): OK (17017 bytes)
- Using ShipBob Staging Environment (`38e2efb5c25a80e4a08ac96b3b433bb0`): OK (10288 bytes)

## 4. Linear Project & Tickets (16/16)

- `P-FBG-4377`: OK (5458 bytes)
- `FBF-345536`: OK (4786 bytes)
- `FBF-345606`: OK (4918 bytes)
- `FBF-345607`: OK (3717 bytes)
- `FBF-345605`: OK (2003 bytes)
- `FBF-345537`: OK (2473 bytes)
- `FBF-345538`: OK (9924 bytes)
- `FBF-345539`: OK (3291 bytes)
- `FBF-345540`: OK (2374 bytes)
- `FBF-345649`: OK (4521 bytes)
- `FBF-345650`: OK (5136 bytes)
- `FBF-345651`: OK (5261 bytes)
- `FBF-345652`: OK (7333 bytes)
- `FBF-345653`: OK (3607 bytes)
- `FBF-345654`: OK (4810 bytes)
- `FBF-345655`: OK (3848 bytes)

## 5. Slack Threads (2/2)

- #service-catalogs (C045GHN7CSV): OK (19866 bytes)
- #eng-shipbob-integration (C09MLEHLERH): OK (18492 bytes)
