# Syncthing

How Escale runs [Syncthing](https://syncthing.net). The module is `features/syncthing`; its screens are in
`app/ui`, under `ui/settings/syncthing`, and the share target is `ui/sync/SyncthingShareActivity.kt`. What it
does for the user: [the guide](user-guide/integrations/syncthing.md).

- **Origin:** [Relais](https://github.com/CommanderSouza/relais-android), the author's fork of
  [Syncthing-Fork](https://github.com/researchxxl/syncthing-android), moved in so that it can be retired.
- **Three layers:**
  - The engine, Syncthing itself: a Go program built as `libsyncthingnative.so`. It is no library but a
    child process, so nothing in it can take Escale down.
  - The wrapper, `com/nutomic/syncthingandroid/`: Syncthing-Fork's Java (service, run conditions, REST
    client, models, config.xml). MPL-2.0, headers and package names kept.
  - The facade, `local/escale/syncthing/`: `Syncthing` is the only door for the rest of Escale.
- **Threads:** the wrapper was written for the main thread. Here all of it runs on one worker thread,
  `SyncthingThread`, whose loop logs what is thrown and goes on. Volley delivers its answers there too. On the
  main thread the service only calls `startForeground` and posts the rest.
- **Off by default.** While `escale_enabled` is false there is no service, thread, notification, job or
  file, and the boot receiver and share target are disabled components. `SyncthingControl` turns them on.
- **Service:** `SyncthingService` is a "special use" foreground service. It starts at boot, after an update
  and when Escale comes to the front; the run conditions decide whether the engine runs in it.
- **Files:** config, keys and index are in `no_backup/syncthing`, the settings in the preferences file
  `syncthing`. Both are out of Android's backup, and Escale's own backup does not contain them. The only
  copy with the private key that leaves the app is the encrypted export the user makes.
- **Screens** talk to the engine through `Syncthing.use { }`, on the worker thread. While the engine runs, the
  config is changed through the REST API, else in config.xml (`ConfigRouter`).
- **Home screen:** `Syncthing.status` feeds the sync widget and the line under the clock, at most once a
  second. The last files come from `/rest/events/disk`, at most every 5 seconds.

## Import

`SyncthingBackup` reads the encrypted zip that Relais, Syncthing-Fork and Escale export: `config.xml`,
`cert.pem`, `key.pem`, `https-cert.pem`, `https-key.pem` and the settings. It is read as a stream, without a
temporary copy; the index inside is ignored and built again by a scan. A file without a password is refused,
as it is an open private key. Nothing changes unless every part is there and the certificate belongs to the config.

Two engines with one identity must never run together, and Syncthing must never take a missing folder for
deleted files:

- An import leaves Syncthing off.
- `RelaisGuard` refuses to start the engine while `local.relais.android` is installed. Android does not say
  whether another app runs, so being installed is enough.
- At the first start after an import, `FolderCheck` pauses every folder whose path or `.stfolder` marker is
  missing. Syncthing itself also stops a folder without its marker.

## Update the engine

Change `syncthingVersion` and `syncthingCommit` in `features/syncthing/build.gradle.kts`
(`git ls-remote https://github.com/syncthing/syncthing.git 'v2.2.0*'`; with an annotated tag, the commit is the `^{}` line) and,
when Syncthing asks for a newer one, `go` in `mise.toml`. Read the release notes for changes to the config
or the REST API. The build clones that commit into `features/syncthing/build/engine`, checks it, and keeps
Go's downloads and caches there as well.

## Update the wrapper

The Java comes from Syncthing-Fork at commit `83d31f01c1ef3a92735755629cc2855195d99a47`. To bring in newer fixes:

```sh
git clone https://github.com/researchxxl/syncthing-android.git && cd syncthing-android
git diff 83d31f01c1ef..main -- app/src/main/java/com/nutomic/syncthingandroid/{http,model,receiver,service,util}
```

Apply what matters by hand, then change the commit above. What differs here:

- no Dagger (`SyncthingApp` hands out the preferences and notifications), no LocalBroadcastManager;
- handlers use `SyncthingThread`, never the main looper;
- strings have the prefix `syncthing_`, as Escale's modules share one list of resources;
- one 64-bit ARM engine, and no quick settings tiles, camera, broadcast control, scripts, theme or language.

## Packaging

Android runs a program only from the folder it unpacked native libraries to. So the app is packed with
`useLegacyPackaging = true`: libraries are compressed in the APK and unpacked at installation.
