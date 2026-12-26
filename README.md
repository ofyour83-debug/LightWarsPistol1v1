# Light Wars Pistol 1v1

Android landscape camera game with CameraX preview, on-device ML Kit pose detection, solo drone practice, and local Wi-Fi / hotspot rooms. ARCore is not required. Android 8.0 (API 26) or newer is required; camera permission is requested when a match starts.

## Build

The lobby is shown before camera, pose detector, and gunshot audio initialization. Camera gameplay requests permission only when practice or a match starts. The project uses Android Gradle Plugin 8.7.2, Gradle 8.9, JDK 17, and Android SDK 35:

```sh
gradle assembleDebug
```

## Multiplayer

Both phones must be connected to the same Wi-Fi network or hotspot. The host creates a room and shares the four-digit code or host IP; the guest can discover the room or enter the IP manually. The host starts the match after the guest connects. Local network discovery depends on the router allowing UDP broadcast and peer-to-peer traffic.

Before a network match starts, both players must mark a detected full-body pose. The lock persists through all rounds, and both clients start after the `PLAYER_LOCKED` handshake and a three-second countdown. Pose landmarks and sampled upper/lower clothing colors are processed locally and are not uploaded; hitboxes are gated on 0.75 color similarity in both regions.

The clothing comparison is a visual heuristic, not person identification: ML Kit Pose Detection returns one detected pose and cannot guarantee that a similarly dressed bystander will be rejected. Treat local-network play as an experimental game mode and do not use it as a safety system.
