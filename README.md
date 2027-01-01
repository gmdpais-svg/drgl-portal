# Roy's Portal — Android app (with background field track log)

The app opens Roy's Portal full-screen and runs the field **track log as a phone service**, so tracks are
recorded with the **screen off, the phone in a pocket, or the app in the background** — like a hand-held GPS.

* Uses the phone's satellite receiver directly (GPS provider) — no network needed to record.
* Keeps the track on the phone and sends it to the office when there is a network (Apps Script `trkPush`).
* Detects arrival at Sites & Camps locations and saves the journey (`trkArrive`), also offline.
* Restarts after the phone is switched off and on, if "Allow all the time" location is given.
* Shows a permanent notification while recording (Android requires this; it also tells the staff member).
* Who is tracked and the hours come from the portal's **⚙ Tracking settings** (super admin).

## Build (GitHub, no software needed on your computer)

1. Create a **private** repository on GitHub (for example `drgl-portal-app`) and upload everything in this folder,
   including the hidden `.github` folder and `keystore/drgl-release.jks`.
2. In the repository: **Settings → Secrets and variables → Actions → New repository secret**
   * Name: `DRGL_KS_PASS`
   * Value: the password in `keystore-password.txt` (delivered separately — keep it safe).
3. Open **Actions → Build the Android app → Run workflow** (it also runs on every upload).
4. After about 5 minutes the APK is under **Releases** (`RoysPortal-1.N.apk`). Send that link to field staff.

Keep the same keystore and password for every build — Android only installs an update over the
existing app when it is signed with the same key.

## Install on a phone

1. Open the APK link on the phone and download it; allow "Install unknown apps" for the browser when asked.
2. Open **Roy's Portal**, sign in as usual. If tracking is on for that person, the app asks for:
   location → notifications → "don't optimise battery". Accept all three.
3. Then in the phone settings for Roy's Portal: Location → **Allow all the time**;
   on Tecno / Infinix / itel / Xiaomi / Huawei also turn on **Auto-start** and set Battery to **No restrictions**.

## Changing the portal address

`app/src/main/res/values/strings.xml` → `portal_url` (now the Apps Script web-app address).
It can also be changed in the app from the "No network" page → *Portal address*.

## Clients' own apps (built from Roy's Portal)

The Super Admin builds each client's app in **Client Portals ▸ (client) ▸ Phone app**. Roy's Portal starts the workflow
**Build a client app** (`.github/workflows/build-client-apk.yml`), which runs `.github/scripts/client_app.py` to give the
app the client's name, colour and icon and its own package (`ng.drgl.client.<name>`), signs it with the same keystore,
and publishes it as a pre-release. Roy's Portal then copies the APK to Drive ▸ Client Portals ▸ (client) ▸ Phone app.

One-time: a fine-grained GitHub token for this repository with **Actions** and **Contents** read and write, pasted in the
Phone app tab. Nothing else changes for Roy's Portal itself.
