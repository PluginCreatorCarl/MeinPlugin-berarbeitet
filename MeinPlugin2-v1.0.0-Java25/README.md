# MeinPlugin2

Modulares Minecraft-Plugin (Paper/Spigot, Java 25) im Paket `de.meinserver.plugin`.

## Projektstruktur

- `src/main/java/de/meinserver/plugin/RankSystem.java`
- `src/main/java/de/meinserver/plugin/ClaimAndPerksSystem.java`
- `src/main/java/de/meinserver/plugin/GameplaySystem.java`
- `src/main/java/de/meinserver/plugin/StaffAndProtectionSystem.java`
- `src/main/java/de/meinserver/plugin/IngameAdminPanel.java`
- `src/main/java/de/meinserver/plugin/MeinPlugin.java`
- `src/main/resources/plugin.yml`
- `build.gradle` & `settings.gradle`
- `.github/workflows/build-plugin.yml`

## Bauen mit GitHub Actions

1. Entpacke diese ZIP-Datei in ein neues GitHub-Repository.
2. Pushe den Code auf den Branch `main`.
3. Öffne den Reiter **Actions** in GitHub – der Workflow kompiliert automatisch mit Java 25 & Gradle.
4. Lade die fertige `.jar`-Datei aus den Artifacts herunter und lege sie in den `plugins/`-Ordner deines Servers.

## Lokal bauen

```bash
gradle clean build
```
