# One EC2 server in the default VPC that runs the whole SeatSure stack with Docker Compose.

data "aws_vpc" "default" {
  default = true
}

# Latest Amazon Linux 2023 (x86_64), published by AWS.
data "aws_ami" "al2023" {
  most_recent = true
  owners      = ["amazon"]
  filter {
    name   = "name"
    values = ["al2023-ami-2023.*-x86_64"]
  }
}

# Strong random Postgres password, kept only in Terraform state and on the server.
resource "random_password" "db" {
  length  = 24
  special = false
}

resource "aws_key_pair" "seatsure" {
  key_name   = "seatsure"
  public_key = file(pathexpand(var.ssh_public_key_path))
}

# Firewall: SSH only from your IP, the API from anywhere. Nothing else is open.
resource "aws_security_group" "seatsure" {
  name        = "seatsure"
  description = "SeatSure API + SSH"
  vpc_id      = data.aws_vpc.default.id

  ingress {
    description = "SSH from my IP only"
    from_port   = 22
    to_port     = 22
    protocol    = "tcp"
    cidr_blocks = [var.my_ip_cidr]
  }

  ingress {
    description = "SeatSure API"
    from_port   = 8080
    to_port     = 8080
    protocol    = "tcp"
    cidr_blocks = ["0.0.0.0/0"]
  }

  egress {
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }
}

resource "aws_instance" "seatsure" {
  ami                    = data.aws_ami.al2023.id
  instance_type          = var.instance_type
  key_name               = aws_key_pair.seatsure.key_name
  vpc_security_group_ids = [aws_security_group.seatsure.id]

  # Runs once on first boot: installs Docker, writes the compose file, starts the stack.
  user_data = templatefile("${path.module}/user_data.sh.tftpl", {
    compose     = file("${path.module}/../deploy/compose.prod.yaml")
    db_password = random_password.db.result
  })
  user_data_replace_on_change = true

  root_block_device {
    volume_type = "gp3"
    volume_size = 20
    encrypted   = true
  }

  metadata_options {
    http_tokens = "required" # IMDSv2 only
  }

  tags = { Name = "seatsure" }
}

# Fixed public IP, so the API URL on your resume never changes.
resource "aws_eip" "seatsure" {
  instance = aws_instance.seatsure.id
  domain   = "vpc"
  tags     = { Name = "seatsure" }
}
