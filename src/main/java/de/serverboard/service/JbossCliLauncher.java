package de.serverboard.service;

import de.serverboard.model.Server;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Opens a PowerShell console and connects the JBoss CLI to the server's management endpoint. */
public final class JbossCliLauncher {
    public void open(Server server) throws IOException {
        String script = createPowerShellScript(server);
        String encodedScript = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
        new ProcessBuilder("cmd.exe", "/c", "start", "", "powershell.exe", "-NoExit",
                "-EncodedCommand", encodedScript).start();
    }

    private String createPowerShellScript(Server server) {
        String controller = controllerAddress(server.getManagementUrl());
        return "$host.UI.RawUI.WindowTitle = 'JBoss Desk - " + quote(server.getName()) + "'; "
                + "Write-Host ''; Write-Host '  JBoss Desk  |  " + quote(server.getName()) + "' -ForegroundColor Cyan; "
                + "Write-Host '  Anwendungs-URL: " + quote(server.getUrl()) + "' -ForegroundColor Gray; "
                + "Write-Host '  Management-URL: " + quote(server.getManagementUrl()) + "' -ForegroundColor Gray; "
                + "Write-Host '  Verbinde JBoss CLI...' -ForegroundColor DarkGray; "
                + "$jbossHome = $env:JBOSS_HOME; "
                + "if ($jbossHome) { $cli = Join-Path $jbossHome 'bin\\jboss-cli.bat' }; "
                + "if ($jbossHome -and (Test-Path $cli)) { & $cli --connect --controller='" + quote(controller) + "' } else { "
                + "Write-Host 'JBOSS_HOME ist nicht gesetzt oder jboss-cli.bat wurde dort nicht gefunden.' -ForegroundColor Red; "
                + "Write-Host 'Bitte JBOSS_HOME auf das JBoss-EAP-Installationsverzeichnis setzen.' -ForegroundColor Yellow }";
    }

    private String controllerAddress(String url) {
        java.net.URI address = java.net.URI.create(url);
        int port = address.getPort() >= 0 ? address.getPort()
                : ("https".equalsIgnoreCase(address.getScheme()) ? 9993 : 9990);
        return ("https".equalsIgnoreCase(address.getScheme()) ? "remote+https://" : "")
                + address.getHost() + ":" + port;
    }

    private String quote(String value) { return value.replace("'", "''"); }
}
