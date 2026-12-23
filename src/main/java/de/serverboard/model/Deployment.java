package de.serverboard.model;

import java.util.Objects;

public final class Deployment {
    private String name;
    private boolean deployed;
    private boolean live;
    private String runtimeStatus;

    public Deployment(String name, boolean deployed) {
        this(name, deployed, false);
    }

    public Deployment(String name, boolean deployed, boolean live) {
        this(name, deployed, live, deployed ? "Deployed" : "Undeployed");
    }

    public Deployment(String name, boolean deployed, boolean live, String runtimeStatus) {
        this.name = requireText(name, "Deployment name");
        this.deployed = deployed;
        this.live = live;
        this.runtimeStatus = runtimeStatus == null || runtimeStatus.isBlank()
                ? (deployed ? "Deployed" : "Undeployed") : runtimeStatus.trim();
    }

    public String getName() { return name; }
    public void setName(String name) { this.name = requireText(name, "Deployment name"); }
    public boolean isDeployed() { return deployed; }
    public void setDeployed(boolean deployed) { this.deployed = deployed; }
    public boolean isLive() { return live; }
    public void setLive(boolean live) { this.live = live; }
    public String getRuntimeStatus() { return runtimeStatus; }
    public void setRuntimeStatus(String runtimeStatus) {
        this.runtimeStatus = requireText(runtimeStatus, "Deployment status");
    }

    private static String requireText(String value, String label) {
        Objects.requireNonNull(value, label);
        if (value.isBlank()) throw new IllegalArgumentException(label + " must not be blank");
        return value.trim();
    }
}
