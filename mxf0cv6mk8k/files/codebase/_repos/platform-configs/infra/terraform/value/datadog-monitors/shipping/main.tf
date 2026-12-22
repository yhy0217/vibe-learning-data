module "common_local_vars" {
  source  = "spacelift.io/faire/common_local_vars/default"
  version = "6.145.0"

  workspace    = terraform.workspace
  pillar       = module.common_local_vars.pillars.value
  pod          = module.common_local_vars.pods.shipping
  product_area = module.common_local_vars.product_areas.shipping
}

locals {
  path       = element(split("/infra/terraform/", abspath(path.root)), 1)
  disclaimer = "This monitor is [**managed by Terraform**](https://github.com/Faire/platform-configs/tree/main/infra/terraform/${local.path}). Do not edit by hand."
  tags = [
    "terraform:true",
    "env:production",
    "pillar:${module.common_local_vars.tags.pillar}",
    "oncall:None",
    "pod:Shipping",
    "faire.pod_specific",
    "team:shipping",
  ]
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
  api_key = data.aws_secretsmanager_secret_version.datadog_api_key.secret_string
  app_key = data.aws_secretsmanager_secret_version.datadog_app_key.secret_string
}

terraform {
  required_version = "1.9.0"

  required_providers {
    aws = {
      source = "hashicorp/aws"
    }
    datadog = {
      source = "DataDog/datadog"
    }
  }
}
