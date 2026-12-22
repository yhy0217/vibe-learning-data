provider "aws" {
  alias               = "backup"
  region              = module.common_local_vars.env._region_backup
  allowed_account_ids = [module.common_local_vars.env.aws_account_id]

  profile = module.common_local_vars.aws_account_profile
  default_tags {
    tags = module.common_local_vars.tags
  }
  assume_role {
    role_arn = module.common_local_vars.terraform_execution_role
  }
}

data "aws_ssm_parameter" "cockroachdb_api_key" {
  provider = aws.primary_region
  name     = "/external/COCKROACHDB_TERRAFORM_API_KEY"
}

provider "cockroach" {
  apikey = data.aws_ssm_parameter.cockroachdb_api_key.value
}

module "cockroachdb_parameters" {
  count = local.uses_infra ? 1 : 0

  source  = "spacelift.io/faire/cockroachdb_parameters/default"
  version = "~> 5.0"

  env         = module.common_local_vars.env
  environment = module.common_local_vars.environment
  name        = module.common_local_vars.name
  tags        = module.common_local_vars.tags

  providers = {
    aws.primary_region = aws.primary_region
    cockroach          = cockroach
  }
}

provider "crdb-sql" {
  for_each = terraform.workspace == "staging" ? {} : { (terraform.workspace) = true }
  alias    = "crdb-sql"
  # use the postgres driver for CockroachDB
  url = local.uses_infra ? module.cockroachdb_parameters[0].cockroach_connection_string : data.terraform_remote_state.infra_state[0].outputs.faire_app_infra_outputs.cockroach_outputs.cockroach_connection_string
}

# This can't be part of faire_app until Terraform supports `count` arguments on providers.
module "cockroachdb" {
  count = local.crdb_enabled ? 1 : 0

  source  = "spacelift.io/faire/cockroachdb/default"
  version = "~> 7.6"

  env                    = module.common_local_vars.env
  environment            = module.common_local_vars.environment
  name                   = module.common_local_vars.name
  in_primary_region      = module.common_local_vars.is_primary_region
  region_enabled         = module.cockroachdb_parameters[0].region_enabled
  shared_cluster         = module.cockroachdb_parameters[0].shared_cluster
  cockroach_cluster_uuid = module.cockroachdb_parameters[0].cockroach_cluster_uuid

  enable_s3_backup_schedule = module.common_local_vars.environment != "staging"

  dms_enabled           = lookup(module.common_local_vars.env, "cockroachdb_dms_enabled", false)
  dms_security_group_id = data.terraform_remote_state.backend.outputs.dms_security_group_id

  providers = {
    sql                = crdb-sql.crdb-sql[terraform.workspace]
    aws.primary_region = aws.primary_region
    aws.backup         = aws.backup
    cockroach          = cockroach
  }
}

module "cockroachdb_users" {
  count = module.common_local_vars.environment != "staging" ? 1 : 0

  source  = "spacelift.io/faire/cockroachdb_users/default"
  version = "~> 5.6"

  environment            = module.common_local_vars.environment
  name                   = module.common_local_vars.name
  in_primary_region      = module.common_local_vars.is_primary_region
  region_enabled         = local.cockroach_outputs.region_enabled
  cockroach_cluster_uuid = local.cockroach_outputs.cockroach_cluster_uuid
  shared_cluster         = local.cockroach_outputs.shared_cluster
  db_name                = local.cockroach_outputs.db_name
  short_env_name         = module.common_local_vars.env._short_name
  shared_infra           = !local.uses_infra
  region                 = module.common_local_vars.region
  fivetran_enabled       = true
  dms_enabled            = true
  dms_tables             = local.dms_tables

  dev_ro_password_rotation_key = "v2"

  providers = {
    aws.primary_region = aws.primary_region
    sql                = crdb-sql.crdb-sql[terraform.workspace]
  }
}

module "datagrail_crdb_readonly_user" {
  count   = terraform.workspace == "production" ? 1 : 0
  source  = "spacelift.io/faire/datagrail_crdb_user/default"
  version = "1.0.2"

  crdb_cluster = {
    cluster_id        = local.cockroach_outputs.cockroach_cluster_uuid
    internal_hostname = local.cockroach_outputs.db_hostname
    schema            = local.cockroach_outputs.db_name
  }
  environment = module.common_local_vars.environment
  name        = module.common_local_vars.name

  providers = {
    sql = crdb-sql.crdb-sql[terraform.workspace]
  }

  depends_on = [module.cockroachdb]
}

moved {
  from = module.cockroachdb_users
  to   = module.cockroachdb_users[0]
}

locals {
  # Keep cockroachdb_parameters in staging so cluster metadata remains until a later teardown step.
  crdb_enabled = local.uses_infra && module.common_local_vars.environment != "staging"

  cockroach_outputs = (local.uses_infra ? {
    for k, v in {
      cockroach_connection_string   = module.cockroachdb_parameters[0].cockroach_connection_string
      db_hostname                   = module.cockroachdb_parameters[0].db_hostname
      region_enabled                = module.cockroachdb_parameters[0].region_enabled
      cockroach_server_cert         = local.crdb_enabled ? module.cockroachdb[0].cockroach_server_cert : null
      db_name                       = local.crdb_enabled ? module.cockroachdb[0].db_name : null
      privatelink_security_group_id = local.crdb_enabled ? module.cockroachdb[0].privatelink_security_group_id : null
      cockroach_cluster_uuid        = module.cockroachdb_parameters[0].cockroach_cluster_uuid
      shared_cluster                = module.cockroachdb_parameters[0].shared_cluster
    } : k => v
  } : data.terraform_remote_state.infra_state[0].outputs.faire_app_infra_outputs.cockroach_outputs)

  crdb_configvars = length(module.cockroachdb_users) > 0 ? {
    COCKROACH_HOSTNAME    = local.cockroach_outputs.db_hostname
    COCKROACH_DATABASE    = local.cockroach_outputs.db_name
    COCKROACH_SERVER_CERT = local.cockroach_outputs.cockroach_server_cert
    COCKROACH_USERNAME    = module.cockroachdb_users[0].db_app_username
  } : {}

  crdb_secrets = length(module.cockroachdb_users) > 0 ? {
    COCKROACH_PASSWORD = module.cockroachdb_users[0].db_app_password
  } : {}
}
