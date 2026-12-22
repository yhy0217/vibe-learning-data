module "common_local_vars" {
  source  = "spacelift.io/faire/common_local_vars/default"
  version = "6.118.0"

  workspace = terraform.workspace

  pillar       = module.common_local_vars.pillars.value
  pod          = module.common_local_vars.pods.shipping
  product_area = module.common_local_vars.product_areas.shipping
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

provider "aws" {
  alias = "primary_region"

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

data "terraform_remote_state" "infra_state" {
  count     = local.uses_infra ? 0 : 1
  backend   = "s3"
  workspace = module.common_local_vars.infrastructure_workspace

  config = {
    bucket         = "faire-us-east-1-default-infra-terraform"
    key            = "aws/${module.common_local_vars.name}/terraform.tfstate"
    region         = "us-east-1"
    dynamodb_table = "infra-terraform"
  }
}

data "aws_secretsmanager_secret_version" "datadog_api_key" {
  secret_id = "/external/DATADOG_API_KEY_FOR_TERRAFORM"
}

data "aws_secretsmanager_secret_version" "datadog_app_key" {
  secret_id = "/external/DATADOG_APP_KEY_FOR_TERRAFORM"
}

data "aws_ssm_parameter" "pagerduty_token" {
  name = "/external/PAGERDUTY_TOKEN"
}

data "aws_ssm_parameter" "confluent_api_key" {
  name = "/external/CONFLUENT_API_KEY"
}

data "aws_ssm_parameter" "confluent_api_secret" {
  name = "/external/CONFLUENT_API_SECRET"
}

data "aws_ssm_parameter" "strongdm_access_key" {
  name = "/external/STRONGDM_TERRAFORM_ACCESS_KEY"
}

data "aws_ssm_parameter" "strongdm_secret_key" {
  name = "/external/STRONGDM_TERRAFORM_SECRET_KEY"
}

provider "sdm" {
  api_access_key = data.aws_ssm_parameter.strongdm_access_key.value
  api_secret_key = data.aws_ssm_parameter.strongdm_secret_key.value
}

provider "confluent" {
  cloud_api_key    = data.aws_ssm_parameter.confluent_api_key.value
  cloud_api_secret = data.aws_ssm_parameter.confluent_api_secret.value
}

provider "datadog" {
  api_key = data.aws_secretsmanager_secret_version.datadog_api_key.secret_string
  app_key = data.aws_secretsmanager_secret_version.datadog_app_key.secret_string
}


data "terraform_remote_state" "k8s_cluster" {
  backend   = "s3"
  workspace = terraform.workspace

  config = {
    bucket         = "faire-us-east-1-default-infra-terraform"
    key            = "aws/k8s-cluster/terraform.tfstate"
    region         = "us-east-1"
    dynamodb_table = "infra-terraform"
  }
}

data "terraform_remote_state" "strongdm" {
  backend   = "s3"
  workspace = terraform.workspace

  config = {
    bucket         = "faire-us-east-1-default-infra-terraform"
    key            = "aws/strongdm-proxy-cluster/terraform.tfstate"
    region         = "us-east-1"
    dynamodb_table = "infra-terraform"
  }
}

data "aws_eks_cluster" "cluster" {
  name = data.terraform_remote_state.k8s_cluster.outputs.k8s_cluster_name
}

provider "mysql" {
  connect_retry_timeout_sec = 30
  endpoint                  = "localhost"
  username                  = ""
  password                  = ""
  tls                       = "skip-verify"
}

data "terraform_remote_state" "backend" {
  backend   = "s3"
  workspace = module.common_local_vars.infrastructure_workspace

  config = {
    bucket         = "faire-us-east-1-default-infra-terraform"
    key            = "aws/backend/terraform.tfstate"
    region         = "us-east-1"
    dynamodb_table = "infra-terraform"
  }
}

provider "mysql" {
  alias = "backend"

  connect_retry_timeout_sec = 30
  endpoint                  = data.terraform_remote_state.backend.outputs.backend_app_infra_outputs.rds_cluster_endpoint
  username                  = data.terraform_remote_state.backend.outputs.backend_app_infra_outputs.rds_cluster_master_username
  password                  = data.terraform_remote_state.backend.outputs.backend_app_infra_outputs.rds_cluster_master_password
  tls                       = "skip-verify"
}

provider "ec" {
  apikey = "skip-key"
}

provider "pagerduty" {
  token = data.aws_ssm_parameter.pagerduty_token.value
}

provider "secrets" {
  aws_region   = module.common_local_vars.region
  aws_profile  = module.common_local_vars.aws_account_profile
  aws_role_arn = module.common_local_vars.terraform_execution_role
}

provider "time" {}

terraform {
  required_version = "1.9.0"

  required_providers {
    aws = {
      source = "hashicorp/aws"
    }
    confluent = {
      source  = "confluentinc/confluent"
      version = ">= 1.57.0"
    }
    datadog = {
      source = "datadog/datadog"
    }
    ec = {
      source = "elastic/ec"
    }
    kubectl = {
      source  = "gavinbunney/kubectl"
      version = ">= 1.7.0"
    }
    mysql = {
      source  = "winebarrel/mysql"
      version = "~> 1.10.2"
    }
    pagerduty = {
      source = "pagerduty/pagerduty"
    }
    sdm = {
      source  = "strongdm/sdm"
      version = "~> 15.0"
    }
    secrets = {
      source  = "spacelift.io/faire/secrets"
      version = ">= 2.0.0"
    }
    cockroach = {
      source  = "cockroachdb/cockroach"
      version = ">= 1.22.0, < 2.0.0"
    }
    crdb-sql = {
      source  = "paultyng/sql"
      version = "0.4.0"
    }
    time = {
      source  = "hashicorp/time"
      version = "0.13.0"
    }
  }
}
