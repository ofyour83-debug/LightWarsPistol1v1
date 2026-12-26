# Light Wars Pistol 1v1

Android landscape camera game with CameraX preview, on-device ML Kit pose detection, solo drone practice, and local Wi-Fi / hotspot rooms. ARCore is not required. Android 8.0 (API 26) or newer is required; camera permission is requested when a match starts.

## Build

The lobby is shown before camera, pose detector, and gunshot audio initialization. Camera gameplay requests permission only when practice or a match starts. The project uses Android Gradle Plugin 8.7.2, Gradle 8.9, JDK 17, and Android SDK 35:

```sh
gradle assembleDebug
```

## Multiplayer

Both phones must be connected to the same Wi-Fi network or hotspot. The host creates a room and shares the four-digit code or host IP; the guest can discover the room or enter the IP manually. The host starts the match after the guest connects. Local network discovery depends on the router allowing UDP broadcast and peer-to-peer traffic.

Pose landmarks are processed locally and are not uploaded. A shot only registers against a detected head/body region at the crosshair, or against the moving practice drone.
