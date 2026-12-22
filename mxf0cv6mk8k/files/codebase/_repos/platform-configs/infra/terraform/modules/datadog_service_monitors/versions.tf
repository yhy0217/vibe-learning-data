# trunk-ignore(tflint/terraform_required_version)
terraform {
  required_providers {
    datadog = {
      source  = "datadog/datadog"
      version = ">= 3.25"
    }
  }
}
