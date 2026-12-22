locals {
  k8s_canary_metrics_thresholds = {
    error_rate_difference        = 3.5
    critical_route_latency_ratio = 2.0 # 200% increase is fairly typical for catalogs due to large requests that scale with option count.
  }

  uses_infra = module.common_local_vars.infrastructure_name == module.common_local_vars.environment
  faire_app_infra_outputs = local.uses_infra ? merge(
    { for k, v in module.faire_app_infra[0] : k => v },
    { cockroach_outputs = local.cockroach_outputs },
  ) : data.terraform_remote_state.infra_state[0].outputs.faire_app_infra_outputs
}

module "faire_app_infra" {
  count = local.uses_infra ? 1 : 0

  source  = "spacelift.io/faire/faire_app_infra/default"
  version = "8.0.0"

  name        = module.common_local_vars.name
  rds_enabled = false
}

module "faire_misk_app" {
  source  = "spacelift.io/faire/faire_misk_app/default"
  version = "~> 10.0"


  faire_app_infra_outputs = local.faire_app_infra_outputs

  name = module.common_local_vars.name

  # Adjust the SLO target to be 99. Unfortunately, catalogs APIs scale with options at this time (2025-03-19), thus we
  # need to lower our SLO target for catalogs from the default of 99.9.
  web_api_slo_target = 99.5

  oncall = module.common_local_vars.oncalls.brand

  # When this value changes, Datadog's own apdex MUST be updated in conjuction,
  # either by the service UI (https://faire.datadoghq.com/apm/services/catalogs/operations/servlet.request/resources)
  # or via API (https://faire.datadoghq.com/api/settings/apdex_threshold).
  # DD ticket: https://help.datadoghq.com/hc/en-us/requests/1166863
  web_api_latency_threshold = 500   # milliseconds
  web_api_default_deadline  = 30000 # milliseconds

  ingress_edge_paths = [
    "/api/catalogs.*",
  ]

  mirror_to_other_regions = true

  # Please add production-ready services only!
  upstream_ingress_services = [
    "edge",
  ]
  upstream_services = [
    "ai-tools",
    "backend",
    "brands",
    "carts",
    "flare-host",
    "inference",
    "settings-boss",
    "shipping",
    "shop-integration",
    "translator",
  ]

  s3_buckets_access_ro = [
    "${module.common_local_vars.s3_bucket_name_prefix}-analytics",
    "${module.common_local_vars.s3_bucket_name_prefix}-analytics-etl-uploads",
    "${module.common_local_vars.s3_bucket_name_prefix}-documents",
    "${module.common_local_vars.s3_bucket_name_prefix}-bulkimportruns",
    "${module.common_local_vars.s3_bucket_name_prefix}-bulkproductexports",
    "${module.common_local_vars.s3_bucket_name_prefix}-brandimagestore",
  ]
  s3_buckets_access_rw = concat([
    "${module.common_local_vars.s3_bucket_name_prefix}-datascience",
    "${module.common_local_vars.s3_bucket_name_prefix}-web-bridge-crawler-output",
    "${module.common_local_vars.s3_bucket_name_prefix}-catalogs-bulkimportruns",
    "${module.common_local_vars.s3_bucket_name_prefix}-catalogs-bulkproductexports",
    "faire-${module.common_local_vars.region}-production-cdn",
    ],

    # Staging buckets that are used by production
    module.common_local_vars.environment == "production" ? [
      "faire-us-east-1-staging-web-bridge-crawler-output",
    ] : [],

    # staging2 is aliased to the prerelease infrastructure/account, which has its own CDN bucket.
    module.common_local_vars.infrastructure_name == "prerelease" ? ["faire-us-east-1-prerelease-cdn"] : [],
  )
  s3_buckets_access_rwd = [
    "${module.common_local_vars.s3_bucket_name_prefix}-catalogs-brandimagestore",
  ]
  tags = module.common_local_vars.tags

  event_consumer_error_rate_threshold = 0.1

  release_canary_monitors = concat(local.web_release_monitors, local.worker_release_monitors)
  release_monitors = {
    "-web"    = { baseline = local.web_release_monitors }
    "-worker" = { baseline = local.worker_release_monitors }
  }

  extra_config_vars = local.crdb_configvars

  generated_unencrypted_secret_config_vars = local.crdb_secrets

  providers = {
    aws.primary_region = aws.primary_region
  }
}
