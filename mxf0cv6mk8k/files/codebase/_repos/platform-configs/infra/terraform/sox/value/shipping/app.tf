locals {
  uses_infra = module.common_local_vars.infrastructure_name == module.common_local_vars.environment
  faire_app_infra_outputs = local.uses_infra ? merge(
    { for k, v in module.faire_app_infra[0] : k => v },
    { cockroach_outputs = local.cockroach_outputs },
  ) : data.terraform_remote_state.infra_state[0].outputs.faire_app_infra_outputs

  # SQS queue name of jobs we want to not page
  ignored_jobs = [
    "fulfillment-create-update-product",   # prone to ShipBob rate limiting
    "fulfillment-sync-inventory-pages",    # prone to ShipBob rate limiting
    "fulfillment-requests-push-to-vendor", # prone to ShipBob rate limiting
    "reconcile-stuck-shipbob-orders"       # prone to ShipBob rate limiting
  ]
}

# Shared secret for data-seeder request auth; only exists on prerelease infrastructure.
data "aws_ssm_parameter" "data_seeder_access_token" {
  count = module.common_local_vars.infrastructure_name == "prerelease" ? 1 : 0

  name = "/data-seeder/envvars/DATA_SEEDER_ACCESS_TOKEN"
}

module "faire_app_infra" {
  count = local.uses_infra ? 1 : 0

  source  = "spacelift.io/faire/faire_app_infra/default"
  version = "8.0.0"

  name        = module.common_local_vars.name
  rds_enabled = false

  # Use backend's string_encryption_key since shipping shares the same database.
  string_encryption_key = data.terraform_remote_state.backend.outputs.backend_app_infra_outputs.string_encryption_key
}

module "faire_misk_app" {
  source  = "spacelift.io/faire/faire_misk_app/default"
  version = "~> 10.0"


  faire_app_infra_outputs = local.faire_app_infra_outputs

  name   = module.common_local_vars.name
  oncall = module.common_local_vars.oncalls.value
  tags   = module.common_local_vars.tags

  ingress_enabled = true

  web_api_latency_threshold = 2000

  ignored_jobs = local.ignored_jobs

  s3_buckets_access_ro = [
    "${module.common_local_vars.s3_bucket_name_prefix}-analytics-etl-uploads",
    "${module.common_local_vars.s3_bucket_name_prefix}-datascience",
    "${module.common_local_vars.s3_bucket_name_prefix}-models",
  ]

  s3_buckets_access_rw = [
    "${module.common_local_vars.s3_bucket_name_prefix}-documents",
  ]

  s3_buckets_access_rwd = [
    "${module.common_local_vars.s3_bucket_name_prefix}-shipping-carrier-dtf-invoices",
  ]

  ingress_edge_paths = [
    "/api/inbound-shipments/.*",
    "/api/v2/shipment/documents.*",
    "/api/v3/shipping/.*",
  ]

  # Please add production-ready services only!
  upstream_ingress_services = [
    "edge",
  ]
  upstream_services = [
    "backend",
  ]

  extra_config_vars = local.crdb_configvars

  extra_web_config_vars    = module.backend_external_rds_access.config_vars["web"]
  extra_worker_config_vars = module.backend_external_rds_access.config_vars["worker"]

  generated_unencrypted_secret_config_vars = merge(
    local.crdb_secrets,
    module.common_local_vars.infrastructure_name == "prerelease"
    ? { DATA_SEEDER_SECRET = data.aws_ssm_parameter.data_seeder_access_token[0].value }
    : {}
  )

  generated_unencrypted_secret_config_vars_by_container_type = module.backend_external_rds_access.db_app_passwords

  providers = {
    aws.primary_region = aws.primary_region
  }

}
