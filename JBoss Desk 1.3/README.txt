JBoss Desk 1.3 - portable Windows-App

Starten: JBoss Desk 1.3.exe
Die App bringt eine eigene Java-Laufzeit mit.

Die Erreichbarkeit wird beim Start und danach jede Minute per TCP-Portprüfung kontrolliert.
Starten/Stoppen erscheint nur bei Adressen, die auf diesen PC zeigen.
Starten verwendet JBOSS_HOME\bin\standalone.bat.
Stoppen sendet :shutdown über die JBoss CLI an den Management-Endpunkt.

Für Start/Stop muss JBOSS_HOME auf das installierte JBoss-EAP-Verzeichnis zeigen.
Die Live-Prüfung prüft den Port der gespeicherten URL; dies bestätigt TCP-Erreichbarkeit, nicht den Zustand einzelner Deployments.
