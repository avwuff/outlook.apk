# Outlook for Android: custom From addresses

Patches the Microsoft Outlook APK so you can send from addresses Outlook doesn't list, such as distribution lists you have **Send As** permission on.

- **Picking From:** tap the account name at the top of the compose screen. **Add or edit From addresses…** lets you enter addresses or domains, one per line, per account.
- **Domains:** an entry such as `@example.com` makes every address at that domain count as yours when replying. It isn't shown in the picker, and doesn't include subdomains. Don't use it for a domain where other people get mail.
- **Reply:** From is set to the first of your addresses found in the original's To, Cc or Bcc. Domains are used only if none of your exact addresses is there.
- **Reply All:** your addresses, and any at your domains, are left off the recipients. The person who wrote the message is kept, even at one of your domains.

For personal use. The APK is Microsoft's and isn't included or for redistribution.

## Layout

```
patch/src/            FromAddresses and PkgContext, the helper classes added to the app
patch/test.sh         tests the address matching on this computer (tests in patch/test/)
patch/stubs/          compile-time stand-ins for the Outlook classes it uses
patch/hook_targets.py the Outlook classes that get hooks
patch/find_dex.py     finds which code files hold them
patch/apply_hooks.py  inserts the hooks into Outlook's code; stops if an anchor no longer matches
patch/build.sh        original APK -> patched, signed APK
patch/build-av.sh     original APK -> patched, renamed, signed "Av Outlook" APK (co-installable)
patch/av_resources.py renames the package, label, authorities and icon for the Av Outlook build
patch/rebuild-av-fast.sh  rebuilds Av Outlook after a code-only change, reusing the last resources
patch/sign.sh         signs an aligned APK
tools/                JDK 21, build-tools 36, platform 36, smali libraries (not committed)
```

The hooks also pin the OAuth redirect URI to Outlook's registered value. It is normally derived from the signing certificate, so it would change when the APK is re-signed.

## Building

For a new Outlook release, follow [UPDATING.md](UPDATING.md). In short, from Git Bash with the original APK in this folder (about 8 minutes):

```sh
patch/build.sh
```

The result is `outlook-from-patched-<abi>.apk`. Use `arm64-v8a` on phones. Python 3 is also needed; set `PYTHON` if it isn't at the path in `build.sh`.

### Signing key

Builds are signed with the same key as withings-sync, and fail without it. The key is not in this folder. On each computer:

1. Put the keystore at `~/.android/withings-sync.keystore`.
2. Add the passwords to `~/.gradle/gradle.properties`:

   ```properties
   withingsSync.keystorePassword=...
   withingsSync.keyPassword=...
   ```

The keystore path and alias are in `patch/signing.properties`. `WITHINGS_SYNC_KEYSTORE`, `WITHINGS_SYNC_KEYSTORE_PASSWORD`, `WITHINGS_SYNC_KEY_ALIAS` and `WITHINGS_SYNC_KEY_PASSWORD` override these.

Android won't update an app across different keys, so uninstall Microsoft's Outlook before the first install.

## Co-installable build (Av Outlook)

`patch/build-av.sh` produces **Av Outlook**: the same patch under a different package (`net.avbrand.avoutlook.mailer`) and name, so it installs *alongside* the real Outlook instead of replacing it. Because the package differs, no uninstall is needed. Keep Microsoft's Outlook for push notifications and use Av Outlook to send or reply.

```sh
patch/build-av.sh ["<original.apk>"] ["<badge.png>"]
```

The result is `AvOutlook-<abi>.apk`. Its icon is Outlook's with a small overlay in the corner taken from `badge.png` — a transparent PNG, `work/av_badge.png` by default. Building takes a few minutes longer than `build.sh` because the resources are decoded and rebuilt for the rename.

Beyond the rename it also:

- **drops broker sign-in**, so it never hands authentication to another app (Link to Windows, Authenticator) and always uses the embedded web page; and
- **keeps OneAuth's identity as Outlook's**, so the OAuth redirect still matches the one Microsoft registered and sign-in works under the new package. The sign-in screens are redirected to open in Av Outlook rather than the installed Outlook.

Both are no-ops in the normal `build.sh`.

After one full `build-av.sh`, a code-only change — not resources, the manifest or the icon — rebuilds faster by swapping the patched code into the previous build instead of decoding the resources again:

```sh
patch/build.sh && patch/rebuild-av-fast.sh
```
