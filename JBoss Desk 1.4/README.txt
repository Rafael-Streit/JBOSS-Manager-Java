JBoss Desk 1.4 - portable Windows-App

Starten: JBoss Desk 1.4.exe
Die App bringt eine eigene Java-Laufzeit mit.

JBoss EAP wird mit einer beschreibbaren Benutzer-Basis gestartet.
Beim ersten Start kopiert die App standalone\configuration aus JBOSS_HOME.
Daten, Logs, Deployments und temporäre Dateien liegen unter:
%USERPROFILE%\.jboss-desk\runtime\<Server-ID>
Die EAP-Installation selbst muss dafür nicht beschreibbar sein.

JBOSS_HOME muss auf die EAP-Installation zeigen.
