output "api_url" {
  value = "http://${aws_eip.seatsure.public_ip}:8080"
}

output "swagger_url" {
  value = "http://${aws_eip.seatsure.public_ip}:8080/swagger-ui.html"
}

output "ssh_command" {
  value = "ssh -i ~/.ssh/seatsure ec2-user@${aws_eip.seatsure.public_ip}"
}
