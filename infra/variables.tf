variable "region" {
  description = "AWS region (the Free plan project is locked to Sydney)"
  type        = string
  default     = "ap-southeast-2"
}

variable "instance_type" {
  description = "2 GB of RAM fits Postgres, Redis, Redpanda and both apps"
  type        = string
  default     = "t3.small"
}

variable "my_ip_cidr" {
  description = "Your public IP with /32, e.g. 49.37.10.20/32. Only this address can SSH in."
  type        = string
}

variable "ssh_public_key_path" {
  description = "Public key used to SSH into the server"
  type        = string
  default     = "~/.ssh/seatsure.pub"
}
