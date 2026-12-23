package de.serverboard.model;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Server {
    private static final String DNS_LABEL = "[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?";
    private static final String IPV4_OCTET = "(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)";
    private static final Pattern URL_PATTERN = Pattern.compile(
            "^https?://(localhost|(?:" + DNS_LABEL + "\\.)*" + DNS_LABEL
                    + "|(?:" + IPV4_OCTET + "\\.){3}" + IPV4_OCTET
                    + "|\\[[0-9A-Fa-f:]+\\])(?::([0-9]{1,5}))?(?:[/?#][^\\s]*)?$",
            Pattern.CASE_INSENSITIVE);

    private String name;
    private String url;
    private String managementUrl;
    private String status;
    private final String legacyNotes;
    private final List<Deployment> deployments = new ArrayList<>();
    private boolean deploymentsSynchronized;
    private String deploymentsSyncedAt = "";
    private String deploymentsSyncError = "";

    public Server(String name, String url, String status, String legacyNotes) {
        this(name, migratedApplicationUrl(url), migratedManagementUrl(url), status, legacyNotes);
    }

    public Server(String name, String url, String managementUrl, String status, String legacyNotes) {
        this.name = requireText(name, "Server name");
        this.url = validateUrl(url);
        this.managementUrl = validateUrl(managementUrl);
        this.status = requireText(status, "Server status");
        this.legacyNotes = legacyNotes == null ? "" : legacyNotes;
    }

    public String getName() { return name; }
    public void setName(String name) { this.name = requireText(name, "Server name"); }
    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = validateUrl(url); }
    public String getManagementUrl() { return managementUrl; }
    public void setManagementUrl(String managementUrl) { this.managementUrl = validateUrl(managementUrl); }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = requireText(status, "Server status"); }
    public String getLegacyNotes() { return legacyNotes; }
    public List<Deployment> getDeployments() { return deployments; }
    public boolean isDeploymentsSynchronized() { return deploymentsSynchronized; }
    public String getDeploymentsSyncedAt() { return deploymentsSyncedAt; }
    public String getDeploymentsSyncError() { return deploymentsSyncError; }
    public void setDeploymentsSyncError(String value) { deploymentsSyncError = value == null ? "" : value; }
    public void setDeploymentsSyncedAt(String value) {
        deploymentsSyncedAt = value == null ? "" : value;
        deploymentsSynchronized = !deploymentsSyncedAt.isBlank();
    }

    public boolean replaceLiveDeployments(Collection<Deployment> liveDeployments) {
        deploymentsSyncError = "";
        boolean firstSync = !deploymentsSynchronized;
        List<Deployment> previous = deployments.stream().filter(Deployment::isLive).toList();
        boolean same = previous.size() == liveDeployments.size() && previous.stream().allMatch(old ->
                    liveDeployments.stream().anyMatch(current ->
                    old.getName().equalsIgnoreCase(current.getName())
                            && old.getRuntimeStatus().equals(current.getRuntimeStatus())));
        if (same && !firstSync) {
            deploymentsSyncedAt = java.time.Instant.now().toString();
            return false;
        }
        java.util.Set<String> liveNames = new java.util.HashSet<>();
        for (Deployment deployment : liveDeployments) liveNames.add(deployment.getName().toLowerCase(java.util.Locale.ROOT));
        deployments.removeIf(deployment -> deployment.isLive()
                || liveNames.contains(deployment.getName().toLowerCase(java.util.Locale.ROOT)));
        deployments.addAll(liveDeployments);
        deploymentsSynchronized = true;
        deploymentsSyncedAt = java.time.Instant.now().toString();
        return true;
    }

    public static boolean isValidUrl(String value) {
        if (value == null) return false;
        Matcher matcher = URL_PATTERN.matcher(value.trim());
        if (!matcher.matches()) return false;
        if (matcher.group(2) != null) {
            try {
                int port = Integer.parseInt(matcher.group(2));
                if (port < 1 || port > 65535) return false;
            } catch (NumberFormatException ex) {
                return false;
            }
        }
        try {
            URI uri = URI.create(value.trim());
            if (uri.getHost() == null) return false;
            String host = uri.getHost();
            if (host.matches("[0-9.]+")) {
                for (String octet : host.split("\\.")) {
                    if (Integer.parseInt(octet) > 255) return false;
                }
            }
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static String validateUrl(String value) {
        String text = requireText(value, "Server URL");
        if (!isValidUrl(text)) throw new IllegalArgumentException("Server URL must be a valid HTTP(S) URL");
        return text;
    }

    private static String migratedApplicationUrl(String value) {
        String text = requireText(value, "Server URL");
        URI uri = URI.create(text);
        int port = uri.getPort();
        if (port != 9990 && port != 9993) return text;
        int appPort = port == 9993 ? 8443 : 8080;
        String scheme = port == 9993 ? "https" : uri.getScheme();
        return scheme + "://" + uri.getRawAuthority().replaceFirst(":\\d+$", ":" + appPort);
    }

    private static String migratedManagementUrl(String value) {
        String text = requireText(value, "Server URL");
        URI uri = URI.create(text);
        int port = uri.getPort();
        if (port == 9993) return "https://" + uri.getRawAuthority();
        if (port == 9990) return "http://" + uri.getRawAuthority();
        int managementPort = "https".equalsIgnoreCase(uri.getScheme()) ? 9993 : 9990;
        String host = uri.getHost();
        if (host == null) return text;
        if (host.contains(":") && !host.startsWith("[")) host = "[" + host + "]";
        return uri.getScheme() + "://" + host + ":" + managementPort;
    }

    private static String requireText(String value, String label) {
        Objects.requireNonNull(value, label);
        if (value.isBlank()) throw new IllegalArgumentException(label + " must not be blank");
        return value.trim();
    }
}
