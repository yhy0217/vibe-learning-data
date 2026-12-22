locals {
  environment_service_name = "${module.common_local_vars.environment}-${module.common_local_vars.name}"

  strongdm_crdb_enabled = local.crdb_enabled && module.common_local_vars.is_primary_region

  strongdm_crdb_cluster = local.strongdm_crdb_enabled ? {
    cluster_id        = local.cockroach_outputs.cockroach_cluster_uuid,
    internal_hostname = local.cockroach_outputs.db_hostname,
    schema            = local.cockroach_outputs.db_name,
  } : null
  strongdm_crdb_shared_cluster = local.strongdm_crdb_enabled ? local.cockroach_outputs.shared_cluster : null
}

module "strongdm_crdb" {
  count   = local.strongdm_crdb_enabled ? 1 : 0
  source  = "spacelift.io/faire/strongdm_crdb/default"
  version = "~> 2.0"

  display_name        = local.environment_service_name
  password_age_keeper = "202610"
  crdb_cluster        = local.strongdm_crdb_cluster
  shared_cluster      = local.strongdm_crdb_shared_cluster
  tags                = module.common_local_vars.tags
  user_type           = "ro"

  depends_on = [
    module.cockroachdb
  ]
  providers = {
    sql = crdb-sql.crdb-sql[terraform.workspace]
  }
}

module "strongdm_crdb_dba" {
  count   = local.strongdm_crdb_enabled ? 1 : 0
  source  = "spacelift.io/faire/strongdm_crdb/default"
  version = "~> 2.0"

  display_name        = local.environment_service_name
  password_age_keeper = "202610"
  crdb_cluster        = local.strongdm_crdb_cluster
  shared_cluster      = local.strongdm_crdb_shared_cluster
  tags                = module.common_local_vars.tags
  user_type           = "dba"

  depends_on = [
    module.cockroachdb,
    # this serializes creating StrongDM users and grants in CRDB
    # and helps avoid lock waiting issues resulting in timeouts
    module.strongdm_crdb
  ]
  providers = {
    sql = crdb-sql.crdb-sql[terraform.workspace]
  }
}
