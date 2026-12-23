## Install from Ubuntu's Official Repository for 20.04 version (Fastest & Guaranteed to Work)

Your ://ubuntu.com mirror is reachable and works without VPN/proxy bypasses. Install Docker and Docker Compose directly from it:
```bash
sudo apt update
sudo apt install -y docker.io docker-compose
sudo systemctl enable --now docker
sudo usermod -aG docker $USER
newgrp docker
```

Update docker group permissions.
```bash
# 1. Ensure your user is in the docker group
sudo usermod -aG docker $USER

# 2. Activate the group change in your current terminal
newgrp docker

# 3. Test again
docker run hello-world
```
(Note: newgrp docker only applies to the single terminal tab where you run it. To make docker work without sudo across all new terminal tabs, VS Code/Cursor terminals, and GUI apps, log out of Ubuntu and log back in—or reboot.)

If you still get permission denied after running newgrp docker, fix the socket ownership directly:
```bash
sudo chown root:docker /var/run/docker.sock
sudo chmod 660 /var/run/docker.sock
```

Check docker verion
```bash
docker --version
Docker version 26.1.3, build 26.1.3-0ubuntu1~20.04.1
```