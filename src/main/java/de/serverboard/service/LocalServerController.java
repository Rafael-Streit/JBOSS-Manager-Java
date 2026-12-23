package de.serverboard.service;

import de.serverboard.model.Server;

import java.io.IOException;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Enumeration;

/** Provides start/stop commands only when the server endpoint resolves to this machine. */
public final class LocalServerController {
    public boolean isLocal(Server server) {
        return isLocalAddress(server.getUrl()) && isLocalAddress(server.getManagementUrl());
    }

    private boolean isLocalAddress(String url) {
        try {
            String host = URI.create(url).getHost();
            if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length() - 1);
            for (InetAddress target : InetAddress.getAllByName(host)) {
                if (target.isLoopbackAddress()) return true;
                Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
                while (interfaces != null && interfaces.hasMoreElements()) {
                    Enumeration<InetAddress> addresses = interfaces.nextElement().getInetAddresses();
                    while (addresses.hasMoreElements()) {
                        if (target.equals(addresses.nextElement())) return true;
                    }
                }
            }
        } catch (Exception ignored) {
            // Unresolvable or non-local endpoints remain monitor-only.
        }
        return false;
    }

    public void start(Server server) throws IOException {
        requireLocal(server);
        String runtimeDir = ServerRuntimePaths.baseDirectory(server).toString();
        URI endpoint = URI.create(server.getUrl());
        String host = endpoint.getHost();
        if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length() - 1);
        int port = endpoint.getPort() >= 0 ? endpoint.getPort()
                : ("https".equalsIgnoreCase(endpoint.getScheme()) ? 443 : 80);
        String script = "$jbossHome = $env:JBOSS_HOME; "
                + "if (-not $jbossHome) { Write-Host 'JBOSS_HOME ist nicht gesetzt.' -ForegroundColor Red; exit 1 }; "
                + "$standalone = Join-Path $jbossHome 'bin\\standalone.bat'; "
                + "$sourceConfig = Join-Path $jbossHome 'standalone\\configuration'; "
                + "if (-not (Test-Path $standalone)) { Write-Host ('Nicht gefunden: ' + $standalone) -ForegroundColor Red; exit 1 }; "
                + "$runtimeDir = '" + quote(runtimeDir) + "'; $logDir = Join-Path $runtimeDir 'log'; "
                + "$configDir = Join-Path $runtimeDir 'configuration'; "
                + "if (-not (Test-Path (Join-Path $sourceConfig 'standalone.xml'))) { Write-Host ('JBoss-Konfiguration nicht gefunden: ' + $sourceConfig) -ForegroundColor Red; exit 1 }; "
                + "New-Item -ItemType Directory -Force -Path @($runtimeDir, $configDir, (Join-Path $runtimeDir 'data'), $logDir, (Join-Path $runtimeDir 'tmp'), (Join-Path $runtimeDir 'deployments')) -ErrorAction Stop | Out-Null; "
                + "if (-not (Test-Path (Join-Path $configDir 'standalone.xml'))) { Copy-Item -Path (Join-Path $sourceConfig '*') -Destination $configDir -Recurse -Force -ErrorAction Stop }; "
                + "$env:JBOSS_BASE_DIR = $runtimeDir; $env:JBOSS_CONFIG_DIR = $configDir; $env:JBOSS_LOG_DIR = $logDir; "
                + "$deskOptions = '-Djboss.server.base.dir=\"' + $runtimeDir + '\" ' "
                + "+ '-Djboss.server.config.dir=\"' + $configDir + '\" ' "
                + "+ '-Djboss.server.data.dir=\"' + (Join-Path $runtimeDir 'data') + '\" ' "
                + "+ '-Djboss.server.log.dir=\"' + $logDir + '\" ' "
                + "+ '-Djboss.server.temp.dir=\"' + (Join-Path $runtimeDir 'tmp') + '\" ' "
                + "+ '-Djboss.server.deploy.dir=\"' + (Join-Path $runtimeDir 'deployments') + '\"'; "
                + "$env:JAVA_TOOL_OPTIONS = (($env:JAVA_TOOL_OPTIONS + ' ' + $deskOptions).Trim()); "
                + "$host.UI.RawUI.WindowTitle = 'JBoss Desk - " + quote(server.getName()) + "'; "
                + "Set-Location (Split-Path $standalone); Write-Host ('JBoss-Daten und Logs: ' + $runtimeDir) -ForegroundColor DarkGray; "
                + "Write-Host 'JBoss wird im Hintergrund gestartet...' -ForegroundColor Cyan; "
                + "$process = Start-Process -FilePath $standalone -WorkingDirectory (Split-Path $standalone) -WindowStyle Hidden -PassThru; "
                + "$deadline = (Get-Date).AddMinutes(3); $isLive = $false; "
                + "while ((Get-Date) -lt $deadline) { "
                + "if ($process.HasExited) { break }; "
                + "$client = [System.Net.Sockets.TcpClient]::new(); "
                + "try { $attempt = $client.BeginConnect('" + quote(host) + "', " + port + ", $null, $null); "
                + "if ($attempt.AsyncWaitHandle.WaitOne(1200)) { $client.EndConnect($attempt); if ($client.Connected) { $isLive = $true; break } } } catch { } finally { $client.Dispose() }; "
                + "Start-Sleep -Milliseconds 800 }; "
                + "if ($isLive) { Write-Host 'JBoss ist live. Dieses Fenster wird geschlossen.' -ForegroundColor Green; exit 0 }; "
                + "Write-Host 'JBoss wurde nicht erreichbar. Die Startausgabe steht in server.log:' -ForegroundColor Red; "
                + "if (Test-Path (Join-Path $logDir 'server.log')) { Get-Content (Join-Path $logDir 'server.log') -Tail 35 }; "
                + "Read-Host 'Enter drücken, um dieses Fenster zu schließen' | Out-Null; exit 1";
        openConsole(script);
    }

    public void stop(Server server) throws IOException {
        requireLocal(server);
        String controller = controllerAddress(server.getManagementUrl());
        String script = "$jbossHome = $env:JBOSS_HOME; "
                + "if (-not $jbossHome) { Write-Host 'JBOSS_HOME ist nicht gesetzt.' -ForegroundColor Red; exit 1 }; "
                + "$cli = Join-Path $jbossHome 'bin\\jboss-cli.bat'; "
                + "if (-not (Test-Path $cli)) { Write-Host ('JBoss CLI nicht gefunden: ' + $cli) -ForegroundColor Red; exit 1 }; "
                + "Write-Host 'JBoss wird heruntergefahren...' -ForegroundColor Yellow; "
                + "& $cli --connect --controller='" + quote(controller) + "' --command=':shutdown'";
        openConsole(script);
    }

    private void requireLocal(Server server) {
        if (!isLocal(server)) throw new IllegalArgumentException("Start und Stopp sind nur für diesen Rechner verfügbar.");
    }

    private void openConsole(String script) throws IOException {
        String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
        new ProcessBuilder("cmd.exe", "/c", "start", "", "powershell.exe", "-NoExit",
                "-EncodedCommand", encoded).start();
    }

    private String controllerAddress(String url) {
        URI endpoint = URI.create(url);
        int port = endpoint.getPort() >= 0 ? endpoint.getPort()
                : ("https".equalsIgnoreCase(endpoint.getScheme()) ? 9993 : 9990);
        return ("https".equalsIgnoreCase(endpoint.getScheme()) ? "remote+https://" : "")
                + endpoint.getHost() + ":" + port;
    }

    private String quote(String value) { return value.replace("'", "''"); }
}
