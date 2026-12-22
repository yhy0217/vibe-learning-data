module "common_local_vars" {
  source  = "spacelift.io/faire/common_local_vars/default"
  version = "6.101.0"

  workspace = terraform.workspace

  pillar       = module.common_local_vars.pillars.epdd_foundations
  pod          = module.common_local_vars.pods.performance_insights
  product_area = module.common_local_vars.product_areas.observability
}

provider "aws" {
  region              = module.common_local_vars.region
  allowed_account_ids = [module.common_local_vars.env.aws_account_id]

  profile = module.common_local_vars.aws_account_profile
  default_tags {
    tags = module.common_local_vars.tags
  }
  assume_role {
    role_arn = module.common_local_vars.terraform_execution_role
  }
}

data "aws_secretsmanager_secret_version" "datadog_api_key" {
  secret_id = "/external/DATADOG_API_KEY_FOR_TERRAFORM"
}

data "aws_secretsmanager_secret_version" "datadog_app_key" {
  secret_id = "/external/DATADOG_APP_KEY_FOR_TERRAFORM"
}

provider "datadog" {
  api_key                       = data.aws_secretsmanager_secret_version.datadog_api_key.secret_string
  app_key                       = data.aws_secretsmanager_secret_version.datadog_app_key.secret_string
  http_client_retry_timeout     = 300 # seconds
  http_client_retry_max_retries = 5
}

terraform {
  required_version = "1.9.0"

  required_providers {
    datadog = {
      source  = "DataDog/datadog"
      version = "4.27.0"
    }
  }
}
