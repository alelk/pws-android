# Testing backup/restore on a real device (Google account)

## How it works

`PwsBackupAgent` uses Android **Key-Value Backup** (KVB):

1. `onBackup()` serialises user data (edited songs, favorites, history, the user's tags and the built-in ones with their
   songs, the priority of every installed book, the theme — plus what still waits in the pending file) to YAML and writes it
   to the KVB stream. If the database is not ready (`DatabaseStartup`), the copy has no edited song, favorite, view or own tag, or
   something that waits could not be read into it, it writes nothing and the previous copy stays in the cloud.
2. Android transports that stream to Google Drive.
3. On restore (first launch after reinstall / `bmgr restore`), `onRestore()` saves the YAML as
   `files/pending_user_restore.yaml` and, unchanged, as `files/pending_user_restore.original.yaml`.
4. The app applies it by parts (`PendingRestore`): at startup and after every install or update of a book it restores
   the records whose book is installed and has the song number, **once**, forces the commit to the disk and replaces the file with what is left. When nothing is left the file is gone;
   `original` stays.

### Files in `filesDir`

| File                                           | What it means                                                                               |
|------------------------------------------------|---------------------------------------------------------------------------------------------|
| `pending_user_restore.yaml`                    | not applied yet: records of books that are not installed or have no such song number yet    |
| `pending_user_restore.original.yaml`           | the last copy as it came. Not there → the pending file was left by 3.4.0–3.8.1              |
| `pending_user_restore.unreadable-<N>.yaml`     | the version with `versionCode` N could not parse it; the next version tries again and joins it with what waits. Only a newer copy from the cloud supersedes it. While it is there, neither the cloud copy nor the safety copy is replaced. `-<N>-<K>`: one more of the same version |
| `pending_user_restore.superseded-<K>.yaml`     | a newer copy came instead of it, not all of it could be read, or it has joined the pending file. The app never reads it |
| `pending_user_restore.original-next.yaml`      | the app was killed while it was looking at a file of 3.4.0–3.8.1 or accepting a copy; the next launch settles it |
| `pending_user_restore.rest-next.yaml`          | the app was killed during a restore; the next launch deletes it and repeats the pass        |
| `user_data_safety_copy.yaml`                   | the database plus the pending file, written after leaving the app; read when `pws.db` is gone or set aside |
| `user_data_safety_copy.unreadable-<N>.yaml`    | the version with `versionCode` N replaced a copy it could not read whole. Never read        |

A manual import uses the same files: records of missing books and songs go to `pending_user_restore.yaml` and wait there. A copy that goes to the
cloud or to a file is the database plus this file.

No copy is deleted because of an error. Errors go to AppMetrica as `pending_restore_unreadable`,
`pending_restore_refused` (attribute `stage`: the section) and `pending_restore_failed` (`stage`: what the app was doing).

A file of 3.4.0–3.8.1 is compared with the database at the first launch of a newer version: if any favorite, view (with
its time), edited song or own tag name of the installed books is already there, their part is taken for applied and only
the rest is kept. So is a part with nothing but book priorities and the theme: it leaves no trace to look for. A file with
a record that cannot be read is taken for not applied.

A restore from a copy adds what is missing and does not overwrite what is on the phone (`RestorePolicy.KeepExisting`): an
edited song, the colour and priority of a tag, a disabled book and a chosen theme stay. A manual import overwrites.

## Prerequisites

- **Real Android device** (or AVD with Google Play Services — "Google APIs" or "Google Play" image,
  not bare AOSP)
- Google account signed in on the device
- **Settings → System → Backup** → "Back up to Google Drive" enabled
- USB debugging enabled, `adb` connected
- Debuggable APK installed (`./gradlew :app-compose:assembleRuDebug`: the commands below use its package)

## Step-by-step

### 1. Create test data

Launch the app, then:

- Open a song, toggle it as a favorite
- View a few songs (history)
- Create a tag and assign it to a song

### 2. Trigger a backup

```bash
# Tell the backup manager that our app has new data to back up
adb shell bmgr backup com.alelk.pws.pwapp

# Force the backup job to run immediately (don't wait for scheduler)
adb shell bmgr run
```

Wait 30–60 seconds. Verify it was uploaded:

```bash
adb shell dumpsys backup | grep -A5 "com.alelk.pws.pwapp"
```

### 3. Find the backup set token

```bash
adb shell bmgr list sets
```

Output example:

```
  Restore set token: 0x0000a1b2c3d4e5f6    : OnePlus 9 (John's phone)
```

Copy the hex token.

### 4. Simulate a fresh install

```bash
# Option A: wipe only app data (quicker)
adb shell pm clear com.alelk.pws.pwapp

# Option B: full reinstall (more realistic)
adb uninstall com.alelk.pws.pwapp
adb install output/compose/pws-app-release-<version>-ru.apk
```

### 5. Trigger restore

```bash
adb shell bmgr restore <TOKEN> com.alelk.pws.pwapp
```

Android calls `PwsBackupAgent.onRestore()`, which writes `pending_user_restore.yaml` and
`pending_user_restore.original.yaml` to the app's `filesDir`.

### 6. Launch the app

Open the app normally and install a book the test data belongs to: until a book is installed, nothing is applied. You
should see favorites, tags, and history of that book restored.

### 7. Check that it is applied once

1. Install only **one** of the books of the backup. Edit the restored song again, remove a favorite, delete a tag.
2. Restart the app three times. Everything stays as you left it; `files/pending_user_restore.yaml` holds only the records
   of the books that are not installed and of songs that the installed edition does not have.
3. Install another book of the backup: its favorites appear, the first book does not change.

## Monitoring

```bash
# Watch backup agent and restore logs
adb logcat -s PwsBackupAgent:V BackupManagerService:V
```

Key log tags: `PwsBackupAgent`, `BackupManagerService`, `FullBackup`.

## Checking the pending file directly

Before launching the app (step 6), you can confirm the files were written; later, what is still waiting:

```bash
adb shell run-as com.alelk.pws.pwapp ls -la files/
adb shell run-as com.alelk.pws.pwapp cat files/pending_user_restore.yaml
```

If you put `pending_user_restore.yaml` there by hand, copy the same file to `pending_user_restore.original.yaml`, too:
without it the app takes yours for a file of 3.4.0–3.8.1 and may decide that it has been applied already.

## Checking backup is enabled / transport

```bash
adb shell bmgr enabled           # should print "Backup Manager currently enabled"
adb shell bmgr list transports   # active transport marked with *
```

The active transport on a device with Google Play Services is typically
`com.google.android.gms/.backup.BackupTransportService`.

## Troubleshooting

| Symptom                                                  | Likely cause                                                                             |
|----------------------------------------------------------|------------------------------------------------------------------------------------------|
| `bmgr run` produces no output and data is not restored   | Device is not signed in or backup is disabled in Settings                                |
| `bmgr restore` exits immediately, no `onRestore` log     | Backup set token is wrong or backup hasn't uploaded yet (wait longer, re-run `bmgr run`) |
| `pending_user_restore.yaml` exists but app shows no data | The books of its records are not installed; or the restore was refused — see the errors above |
| `pending_user_restore.unreadable-<N>.yaml` appeared      | YAML may be malformed; this version does not try it again, the next one does             |
| `run-as` fails                                           | APK is not debuggable (use debug or `debuggable true` release build)                     |

## What is NOT backed up (by design)

Only the YAML produced by `PwsBackupAgent` is sent to Google. Not in it: the books (they are installed again), the settings of
the app other than the theme, purchases, the consent to telemetry.

Device-to-device transfer works with files: `data_extraction_rules.xml` / `backup_rules.xml` exclude what only a key of this
phone opens and what describes such a file; the file-by-file table is in
[`data-security.md`](data-security.md#files-of-the-app-backup-and-device-transfer). The safety copy and the pending files are not
excluded. Whether the transfer of this app runs on files at all is not checked on a device.
