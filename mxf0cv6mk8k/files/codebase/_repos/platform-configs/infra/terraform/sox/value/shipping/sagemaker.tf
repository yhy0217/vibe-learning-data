locals {
  sagemaker_endpoint_names = [
    "*",
  ]
}

resource "aws_iam_role_policy" "sagemaker_inference" {
  name = "sagemaker"
  role = module.faire_misk_app.iam_role_id

  policy = templatefile("files/sagemaker-inline-policy.json.tpl", {
    region         = module.common_local_vars.region,
    names          = local.sagemaker_endpoint_names
    aws_account_id = module.common_local_vars.env.aws_account_id
  })
}
