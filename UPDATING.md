# Updating to a new Outlook release

About 10 minutes, mostly waiting. Your account, mail and From addresses stay on the phone.

## 1. Download the new Outlook

From [APKMirror](https://www.apkmirror.com/apk/microsoft-corporation/microsoft-outlook/), get the version you want:

- Type **APK**, not **BUNDLE** (`.apkm` won't work)
- Architecture **arm64-v8a**
- A version the same as or newer than the one on your phone; Android refuses downgrades

Save it in this folder and keep its original file name.

## 2. Build

In **Git Bash**, in this folder:

```sh
patch/build.sh
```

It uses the most recently saved arm64-v8a original here. To choose one, pass its name in quotes:

```sh
patch/build.sh "com.microsoft.office.outlook_5.2649.0-42649041_minAPI29(arm64-v8a)(nodpi)_apkmirror.com.apk"
```

The first lines show the version being patched, so check it's the new one. The build confirms the download is signed by Microsoft, and ends with:

```
DONE: outlook-from-patched-arm64-v8a.apk
```

If you see `STOPPED` or an error, don't install anything. Any `outlook-from-patched` file there is from an earlier build.

## 3. Install

Install **over** the app on your phone. Don't uninstall it first.

- **By file:** copy `outlook-from-patched-arm64-v8a.apk` to the phone and open it.
- **By USB**, with USB debugging on:

  ```sh
  tools/platform-tools/platform-tools/adb.exe install -r outlook-from-patched-arm64-v8a.apk
  ```

The first time only, uninstall Microsoft's own Outlook, because it has a different signature.

## 4. Check it

1. Outlook opens and is still signed in.
2. New email, tap the account name at the top: your From addresses are listed.
3. Send from one of them to an outside mailbox and check the sender.
4. Reply to a message sent to one of them: From is already set to it.
5. Reply All to it: your own address is not among the recipients, and you don't get a copy.

Then delete the older original APK if you like.

## If something goes wrong

### Installing

| Message | Cause and fix |
| --- | --- |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, "App not installed" | The installed Outlook has a different signature (Microsoft's, or another key). Uninstall it, then install. You'll need to sign in and enter your From addresses again. |
| `INSTALL_FAILED_VERSION_DOWNGRADE` | The phone has a newer version. Patch that version or later. |
| `INSTALL_FAILED_NO_MATCHING_ABIS` | Wrong architecture. Use arm64-v8a. |

### If the build stops

| Message | Cause and fix |
| --- | --- |
| `not signed by Microsoft` | Not a genuine APK. Delete it and download again. |
| `signature is invalid, or this is a bundle` | Damaged download, or an `.apkm`. Get the plain APK. |
| `Signing key is not configured`, `keystore was not found` | Set up the key: see [Signing key](README.md#signing-key). |
| `No such file` under `tools/` or for Python | Set up the tools: see below. |
| `Classes not found`, `method changed`, `anchor matched`, `matched N methods` | Microsoft changed code the patch hooks into. See the next section. |

### When Microsoft has changed the code

The build stops instead of guessing, and your installed version keeps working, so there's no rush. Either wait for another release, or have the patch adjusted. In Claude Code, from this folder:

> Read README.md and UPDATING.md. `patch/build.sh` stopped on the new Outlook APK with this message: (paste it). Work out what changed and update the patch.

What each hook in `patch/apply_hooks.py` does, for whoever adjusts it:

| Class and method | Hook |
| --- | --- |
| `OutlookApplication.attachBaseContext` | Keeps the app context, used for storage |
| `AccountPickerView.makeAccountEntries` | Adds your addresses and the edit row to the compose picker |
| `AccountPickerView$3.onItemSelected` | Opens the editor when the edit row is tapped |
| `ComposeViewModel.getFromAccount` | Accepts your addresses as a valid From |
| `ComposeViewModel.setupFromEmailFromReferenceMessage` | Sets From on Reply |
| `ComposeUtility.hasSameEmail` | Leaves your addresses off Reply All |
| `ComposeUtility.buildReplyAllToRecipients` | Keeps the sender when they are at one of your domains |
| `ComposeViewModel.setupReferenceMessage` | Takes your addresses out of the stored Reply All draft, which is what gets sent |
| `AccountPickerView.bind` | Adds a row for an address matched by domain, so the picker can show it |
| `PackageHelper.getSha1SignatureForPackage` | Keeps Outlook's registered sign-in redirect URI |

- Class paths are in `patch/hook_targets.py`. The disassembled code of the last build is in `work/build/smali/`.
- Run `patch/test.sh` after changing `FromAddresses.java`.
- All of it relies on Outlook's own alias support: `OMAccount.getRawAliases()` and `DraftManager.setDraftSenderEmail()`. If a method has moved, look for the code that calls those.
- The `require(...)` checks guard the registers a hook uses. Recheck the registers before changing one; don't just delete it.
- If Microsoft ever lets you pick any From address, you no longer need this patch.

## Setting up another computer

`tools/` isn't in git. Copying the folder from this computer is easiest. You also need:

- Windows with [Git for Windows](https://gitforwindows.org/), which includes Git Bash
- Python 3. If it isn't at the path in `patch/build.sh`, run `PYTHON=/path/to/python.exe patch/build.sh`
- The signing key: see [Signing key](README.md#signing-key)

To rebuild `tools/` from downloads instead:

| Folder | Contents |
| --- | --- |
| `tools/jdk/jdk-21.0.13.1+2/` | Temurin JDK 21 for Windows x64 |
| `tools/build-tools/android-16/` | `build-tools_r36_windows.zip` from `dl.google.com/android/repository/` |
| `tools/platform/` | `platform-36_r02.zip` from the same place |
| `tools/platform-tools/` | `platform-tools_r37.0.4-win.zip` from the same place (only for USB install) |
| `tools/smali/` | `smali`, `smali-baksmali`, `smali-dexlib2`, `smali-util` 3.0.10 from Google Maven; `antlr-runtime` 3.5.2, `stringtemplate` 3.2.1, `guava` 33.3.1-jre, `failureaccess` 1.0.2, `jcommander` 1.82, `jsr305` 3.0.2 from Maven Central |
