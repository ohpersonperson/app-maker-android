# App Maker — Android app

App maker for Ryan's abliterated models. One native Activity, no Gradle,
no dependencies beyond stdlib + org.json — same Gradle-free build as
the Heretic APK (`javac` + `d8` + `aapt2` + `apksigner` + `zipalign`).

## The routing rule (Ryan's words)

- **Ostral, the 4B** — interface and brainpower. It designs the app:
  screens, layout, copy, UX flow, simple logic. "Design with Ostral"
  sends the idea to the Ostral endpoint and renders a blueprint with
  an explicit split of Ostral tasks vs heavy tasks.
- **Quinn 14B and higher** — anything outside Ostral's purview. "Build
  heavy" sends the blueprint's heavy tasks to the Quinn endpoint and
  shows the returned code. A lane override (Auto / Ostral only / Heavy
  only) forces either lane.
- **Weighted for Ostral** — heavy patterns auto-log to the Weighting
  Queue. Approving one marks it "weighted into Ostral", so the purview
  grows over time. Patterns can also be logged by hand.

Projects save in the Library (searchable, on-device, app-private
storage). Model names, endpoints, locations, statuses, and the purview
boundary text are all editable in Settings.

## What the APK is — and is not

- **Is:** a front door for the models. Health check on open, idea
  composer, two lanes, library, weighting queue, settings.
- **Is not:** the models themselves. No model lives inside this APK.
  Ostral stays on the S20, served by llama-server; Quinn and Dark
  Scarlett stay on Kaggle. If a server is down, the app says so plainly
  and names how to start it — it never claims a model answered when it
  did not.

## Endpoints

- Ostral default: `http://127.0.0.1:8080` (llama-server on the S20).
- Quinn default: empty — paste the Kaggle session URL in Settings when
  a session is up. Kaggle sessions move, so the URL changes each time.

**On a phone other than the S20:** `127.0.0.1:8080` means that phone
itself, not the S20. The Ostral lane only answers from the V35 (or any
other phone) if the S20's server is reachable from it — point the
Ostral endpoint at the S20's Tailscale address once its server is
opened with `--host 0.0.0.0`.

## Files

- `app/src/main/AndroidManifest.xml` — package `com.ostral.appmaker`,
  minSdk 26, targetSdk 34, INTERNET, cleartext loopback allowed
- `app/src/main/java/com/ostral/appmaker/MainActivity.java` — whole app
- `app/src/main/res/layout/activity_main.xml` — Maker / Library / Queue / Settings UI
- `app/src/main/res/values/strings.xml`
- `build.sh` — manual build, no Gradle: javac + d8 + aapt2 + apksigner + zipalign

## Build (needs Android SDK + JDK — see build.sh, or use CI)

```
./build.sh
```

Output: `appmaker.apk` (signed, installable by sideloading). In CI the
permanent keystore arrives as the `KEYSTORE_BASE64` secret, so updates
install in place; without it, the build falls back to a throwaway debug
keystore.

Install on the S20 or V35: copy the APK to the phone, tap it, allow
"Install unknown apps" for the app you open it from (Chrome/Files),
then install. The app needs Ostral running in Termux on the S20 first —
check `curl -s http://127.0.0.1:8080/health` there.
