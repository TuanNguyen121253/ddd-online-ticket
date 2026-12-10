## How to run docker and generate ticket data
docker compose file is in
```text
ddd-online-ticket/
└── environment/docker-compose-dev.yml
```

### Set up PROJ_ROOT in IntelliJ
Setting (Ctrl + Alt + S) -> Tools > Terminal -> Environment -> Add New
PROJ_ROOT=/home/tuan888/Software Engineer/Java Projects/ddd-online-ticket

```bash
cd "$PROJ_ROOT"
# -d: Detached Mode, docker runs in the background even when the tab is closed.
# Need to stop it with down: docker-compose -f environment/docker-compose-dev.yml down
docker compose -f environment/docker-compose-dev.yml up
# Check log
docker compose -f environment/docker-compose-dev.yml logs -f
# list all docker files
docker ps
```
