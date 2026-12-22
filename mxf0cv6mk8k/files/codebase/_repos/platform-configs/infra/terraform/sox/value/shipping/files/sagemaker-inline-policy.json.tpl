{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Action": "sagemaker:InvokeEndpoint",
      "Effect": "Allow",
      "Resource": ${jsonencode(formatlist("arn:aws:sagemaker:${region}:${aws_account_id}:endpoint/%s", names))}
    }
  ]
}
