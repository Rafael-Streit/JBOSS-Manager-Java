# JBoss Desk

JBoss Desk is a Windows Java desktop app for saved JBoss EAP connections, server health, management details, logs, and deployment status.

## Requirements

- JDK 17 or newer to build from source
- Maven 3.8 or newer to build from source
- JBoss EAP installed locally and `JBOSS_HOME` set for CLI access and local start/stop
- Windows for PowerShell, the JBoss CLI launcher, and local process controls

## Build and launch

```powershell
mvn package
java -jar target/jboss-desk-1.6.1.jar
```

## Tests and quality checks

```powershell
mvn test      # unit tests
mvn verify    # unit tests, integration tests, package, and coverage report
```

Unit tests use JUnit Jupiter. Maven Failsafe runs integration tests named `*IT`; they use temporary directories, an in-process HTTP server, and an injected management-command boundary, so they do not need a local JBoss installation. Unit reports are written to `target/surefire-reports/`, integration reports to `target/failsafe-reports/`, and JaCoCo coverage to `target/site/jacoco/`. The same `verify` command runs in the Windows GitHub Actions workflow.

## Project layout

```text
src/main/java/de/serverboard/
├── JBossDeskApplication.java
├── model/       # Server and deployment state
├── persistence/ # Local JSON storage and legacy TSV migration
├── service/     # Management CLI, monitoring, local controls
└── ui/          # Swing dashboard and details

src/test/java/de/serverboard/
├── model/        # URL and deployment synchronization unit tests
├── persistence/  # JSON codec and storage/migration integration tests
└── service/      # Management mapping and HTTP/deployment monitor tests
```

## Server addresses

Each saved server has two addresses:

- **Application URL** is checked for HTTP status and opened in the browser. Typical local EAP default: `http://localhost:8080`.
- **Management URL** is used by JBoss CLI for server information, logs, deployments, and stop commands. Typical local EAP default: `http://localhost:9990`.

Existing JSON/TSV entries are migrated automatically. Old entries using ports 9990/9993 are treated as management addresses, with the conventional application port 8080/8443 suggested. Review the addresses after migration, especially where EAP uses custom ports.

## Monitoring and deployments

The app checks the application URL at startup and once per minute. A 2xx/3xx response is healthy; a 4xx/5xx response is shown as an HTTP warning while still indicating that the server responded. When TLS verification fails, the app performs a TCP fallback and shows the certificate/HTTP detail in the badge tooltip. Certificate validation is never disabled.

Standalone deployment state is synchronized from the JBoss management model at startup and once per minute. The dashboard keeps locally entered deployment notes separately; live deployments are read-only and show the runtime status. If the management endpoint is unavailable, the last saved deployment snapshot remains visible.

The Details view reads product/version, runtime information, recent server logs, and live deployments through the management CLI. Management access must be enabled and permitted for the current Windows user. The CLI executable is resolved from `JBOSS_HOME\bin\jboss-cli.bat`.

Local start/stop is available only when both saved endpoints resolve to this computer. Start uses `JBOSS_HOME\bin\standalone.bat`; stop sends `:shutdown` to the management endpoint. Runtime configuration, logs, and data are written under `%USERPROFILE%\.jboss-desk\runtime`.

## Local data

The server list is stored as JSON at `%USERPROFILE%\.jboss-desk\servers.json`. Existing `%USERPROFILE%\.jboss-desk\servers.tsv` data is imported on first launch. Live deployment snapshots and local notes are stored in the same JSON file.
