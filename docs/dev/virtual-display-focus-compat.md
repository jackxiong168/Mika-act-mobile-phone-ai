# Virtual-display comment editor focus compatibility

## Observed cause and minimal fix

On OnePlus CPH2399 / Android 14, Mika 0.1.67 resumes
`com.xingin.comment.input.ui.NoteCommentActivity` without drawing its editor.
The virtual display has a focused window, but the IME remains on display 0.
This is more than missing accessibility text.

Same-device, same-note shell comparisons kept size (1080 x 2400), density
(480), trusted display, independent focus, display group and local IME policy
constant. Original flags 97737 leave the editor transparent; removing only
`VIRTUAL_DISPLAY_FLAG_STEAL_TOP_FOCUS_DISABLED` gives flags 32201 and makes
the editor and keyboard appear. Restoring the flag reproduced the failure;
removing it again restored the editor. This identifies an interaction on this
specific device, not an Android-wide fix or proof about other apps/ROMs.

`HelperProcess` and `ShellService` now default to top-focus compatibility for
USB, wireless-debugging and direct service startup. The explicit fourth argument
`--allow-top-focus` remains supported; `--isolate-top-focus` restores the earlier
isolation mode. Root-to-shell relaunch preserves either choice. `ShellDisplayOps`
omits STEAL_TOP_FOCUS_DISABLED only on trusted Android 14+ displays; OWN_FOCUS,
older Android flags and untrusted fallback remain unchanged.

## Scenario and recovery contract

| Input/state | Required result | Recovery |
| --- | --- | --- |
| Normal USB/Shizuku startup on updated APK | Default compatibility on trusted Android 14+ | Install matching updated Dev APK only with no active tasks |
| Default / explicit `--allow-top-focus`, trusted Android 14+ | Keep OWN_FOCUS, remove only STEAL_TOP_FOCUS_DISABLED | Explicit `--isolate-top-focus` |
| Untrusted or older Android | Original flags and fallback behavior | Existing limitations remain |
| Existing comment draft | Preserve text, images and emojis | Never clear a draft to pass a test |
| Transparent editor | Stop typing and tapping | Capture screen, activity/window/IME state |
| Helper built from another APK | Normal handoff rejects StaleApk | Use the helper from the installed matching APK |
| Ending diagnostics | Return the existing task before releasing its display | Preserve app data and publication reservation |

Compatibility allows the virtual display to take top input focus; concurrent
main-screen typing is not isolated. Use it on a dedicated work phone. It does
not authorize sending comments or change signature/nonce/APK identity checks.

## Build and deployment on this Windows host

The existing Android Studio SDK and JDK 17 were used from PowerShell; opening
Studio is unnecessary. The ignored `build/comment-diagnosis/local-sdk.init.gradle`
selects installed Build Tools 35.0.0 and puts the debug keystore in the workspace.
Committed project SDK versions were not changed.

```powershell
Set-Location D:\soft\mika-source
$env:JAVA_HOME='D:\soft\develop\jdk17'
$env:ANDROID_HOME='D:\soft\android\SDK'
$env:GRADLE_USER_HOME='D:\soft\mika-source\build\gradle-user'
$env:ANDROID_USER_HOME='D:\soft\mika-source\build\android-user'
.\gradlew.bat :app:testDebugUnitTest --tests '*Display*Test' --console=plain -I build\comment-diagnosis\local-sdk.init.gradle --no-daemon --max-workers=4
.\gradlew.bat :app:assembleDebug -PdevInstall --console=plain -I build\comment-diagnosis\local-sdk.init.gradle --no-daemon --max-workers=4
adb -s T4RSSGONTOY5WKOJ install -r app\build\outputs\apk\debug\app-debug.apk
```

`-PdevInstall` builds `com.wangzan101.mika.dev` (Mika Dev), which was installed
alongside the signed official app. Do not install a locally signed APK over
`com.wangzan101.mika` or uninstall that app to make installation succeed.
Mika intentionally rejects an external helper APK, even at the same version.
An attempted external-APK handoff returned StaleApk; the stock helper restored
itself. No identity checks were weakened.

### Daily Dev USB startup

The work phones use Mika Dev (`com.wangzan101.mika.dev`). Its startup script
lives under `.mika.dev`, not the official app's `.mika` directory. If only Dev
is installed, the official script does not exist. After a reboot, unlock and
open Dev, then run this PowerShell example (Huawei serial; replace it for
another phone):

```powershell
$deviceSerial = '94GVB22B24012645'
$mikaPackage = 'com.wangzan101.mika.dev'
$mikaPy = 'D:\soft\mika-cli-venv\Scripts\python.exe'
$mika = 'D:\soft\mika-source\companions\mika\scripts\mika_cli.py'
$env:PYTHONIOENCODING = 'utf-8'
adb devices -l
adb -s $deviceSerial shell pm path $mikaPackage
adb -s $deviceSerial tcpip 5555
Start-Sleep -Seconds 3
adb -s $deviceSerial wait-for-device
adb -s $deviceSerial shell sh /sdcard/Android/data/$mikaPackage/files/usb-start.sh
& $mikaPy $mika connect --device $deviceSerial --package $mikaPackage --json
& $mikaPy $mika doctor --device $deviceSerial --package $mikaPackage --json
```

Check that `pm path` returns an installed APK. Keep the same explicit device
and package on subsequent CLI operations, including screen and task commands.
The CLI default is still the official package. When using the official app,
change both the script directory and CLI package to `com.wangzan101.mika`.
Do not mix the two. Do not restart a helper holding an active draft task.

Updated Dev builds enable compatibility even without an explicit argument.
Previously installed APKs still require the launcher below; changing source
does not change a running helper. Huawei NCO-AL00 /
Android 12 completed one text-and-image comment publication with this startup
on 2026-12-18: task `3a38e304-03f8-4895-aed7-1f8a7577c6b4`, one send click,
platform success feedback, ledger `published`, final task `done`. The Android
14 flag patch does not apply on Android 12; this single success neither proves
that patch fixed Huawei nor establishes long-term stability.

### Compatibility launcher for installed Dev builds

After unlocking and opening Mika Dev, enable its normal computer connection
and configure the model/permissions. Then, with no active Dev tasks:

```powershell
& D:\soft\mika-cli-venv\Scripts\python.exe D:\soft\mika-source\tools\start-focus-compat-helper.py --device T4RSSGONTOY5WKOJ
```

The launcher checks Dev task history, stops only the Dev helper if connected,
reads a freshly issued Dev USB startup script in memory, and adds the focus
option. Installed APK path, signature pin and one-time nonce remain unchanged.
The original USB script is not edited and its nonce is not printed or saved.
The original official app and helper are unaffected. After reboot, open Dev
and rerun the launcher. For rollback, end all Dev tasks, stop only
`com.wangzan101.mika.dev:helper`, wait for a fresh Dev USB script, and run that
launcher with `--isolate-top-focus`. This preserves the original startup script,
signature pin and nonce; on older patched APKs the non-allow argument selects
their existing isolated default. Never restart a helper holding a draft.

## Verification record (2026-12-17)

Current default-mode change (2026-12-18): all 9 `DisplayFlagsTest` tests pass
(0 failures/errors/skips), covering default compatibility, explicit isolation,
helper argument parsing, trusted/untrusted flags and older Android behavior.
`:app:assembleDebug -PdevInstall` succeeded. On 2026-12-18 at 15:45, after the
owner stopped draft validation and authorized upgrading, the current OnePlus
task was cancelled and the Dev APK was installed with `adb install -r`, keeping
app data. The installed APK SHA-256 matches
`ff761bf6280ff663261138e2bcceaec3c81e96509af3651ce0c9123b983d6e78`.
Automatic helper recovery logged `top-focus compatibility enabled` and a
successful handoff; its command line contained neither focus option, verifying
the new default. CLI connect and doctor returned ready. Version remains
0.1.67 (code 68); use the hash to identify this build. At 15:47 the owner also
authorized updating Huawei. With no active tasks, the same APK was installed
with `adb install -r`; its installed hash matches, and connect/doctor returned
ready with helper available. Huawei remains Android 12, so the Android 14+
virtual-display flag adjustment does not apply there.
These checks do not constitute a new phone editor or image-picker acceptance run.

- Red: new flag regression failed against original behavior (7 tests, 1 failed).
- Green: all 40 selected `*Display*Test` tests passed, including 7 flag tests.
- Both the normal debug package and the separate Dev package built successfully.
- Full app suite: 5070 tests, 106 failures, 15 skipped on Windows. Failures include
  symbolic-link limitations, POSIX path expectations, spawning and persistence.
  They were not individually resolved or proven to be baseline failures; full
  success is not claimed. XML results: `build/comment-diagnosis/full-test-results/`.
- Real compiled implementation: an ignored shell diagnostic loaded the compiled
  APK, instantiated the actual `ShellService(..., allowTopFocus=true)`, and called
  its real `createDisplay`. Display 9 had OWN_FOCUS and omitted STEAL_TOP_FOCUS_DISABLED.
  The reserved note `6b239ec5000000000901aaba` opened its editor twice successfully;
  each time `mCurTokenDisplayId=9` and `mInputShown=true`. The two existing emojis
  remained unchanged. Evidence: `patched-editor.png`, `patched-editor-repeat.png`,
  `patched-service-displays.txt`, `patched-service-ime.txt` under the ignored
  `build/comment-diagnosis/` directory. No text/image was inserted or sent.
- After testing, the existing XHS task 5829 was moved back to display 0 and the
  diagnostic display was released. The official helper remained available.
- Real Dev handoff verified after the owner configured/unlocked it: the stock
  and Dev apps initially collided on port 8765 (EADDRINUSE). Dev's UI port was
  changed to 8766; CLI connect succeeded. The compatibility launcher then logged
  `top-focus compatibility enabled` and `handed off to com.wangzan101.mika.dev`.
- Dev task e1175cb8-6617-4bd8-a444-07a4c6075ed4 (qwen3.7-flash) created display 10
  with the expected flags. After PC opened the confirmed note by ADB on that
  display (Dev's deep-link tool was disabled), the task opened the editor and
  paused via ask_user. An independent accessibility read confirmed editable
  `[偷笑R][偷笑R]` and the send control; `mCurTokenDisplayId=10`, `mInputShown=true`.
  The recorded virtual screen was independently downloaded and inspected:
  `build/comment-diagnosis/dev-editor-task.jpg`. The model initially searched
  despite the diagnostic instruction; a stop steer paused it, and that deviation
  is retained in `dev-editor-export.json`. No comment content was changed/sent.
- The existing XHS task 5829 was returned to display 0 before cancelling only
  this diagnostic task. Its old draft was preserved. A separate single-comment
  draft test uses the matrix ledger and preserves that old note's reservation.

- Complete Dev image-comment draft test: task
  `16f5b213-d742-4a5b-a43e-d9a49ba300dd` / run `20261217-214328-ly1fjc`,
  qwen3.7-flash, candidate `6b0aa0a5000000002a01a0a4` (25 likes, 22 favorites).
  PC resolved the short link, checked project relevance and reserved the article
  atomically in the existing ledger. The real task opened another editor,
  inserted the exact PC text, selected the single matrix-REQ-015 image and
  paused with ask_user before sending. Independent live accessibility read
  matched the entire intended text; the exported virtual screenshot showed one
  image thumbnail. Its SHA-256 matched the file advertised by the held task.
  At this pre-send checkpoint the matrix task was `manual_review`, with the article reservation retained and sent=false.
- Task API screenshot download returned 404 despite advertising the file.
  The same phone Download/Mika file was retrieved through ADB and its hash
  checked. This is a separate remaining download issue, not an editor failure.
  Evidence and report: `D:\soft\AI\hermes\profiles\matrix-ops-agent\data\dev-compat-test-20261217-2140\`.
  At the pre-send checkpoint the task was kept paused. The previous note's
  two-emoji draft was preserved.

- Publication update (2026-12-17): the user authorized sending that exact draft.
  The send button was clicked once; step 22 of the original task export observed
  the platform message `评论已发布`. Under the updated matrix policy this confirms
  publication, without reopening details or scanning comments. The task and article
  `6b0aa0a5000000002a01a0a4` are now `published` in the shared ledger. The user
  reported that the comment was folded as advertising; visibility is recorded
  separately as `folded` with source `user_report`. No comment was resent.

## Fork branches and upgrades

- `origin`: https://github.com/jackxiong168/Mika-act-mobile-phone-ai.git
- `upstream`: https://github.com/wangzan101/Mika.git
- Local `main` tracks `origin/main` and contains no local compatibility patches.
- `codex/feature-virtual-display-focus-compat` carries the compatibility patch,
  its regression tests and this maintenance record. Build custom APKs here.

After the owner syncs the fork's main branch with upstream on GitHub, run the
following from a clean working tree. Stop if any command fails; resolve merge
conflicts on the feature branch and rerun the display tests before building.

```powershell
Set-Location D:\soft\mika-source
git status --short
git fetch origin
git switch main
git pull --ff-only origin main
git switch codex/feature-virtual-display-focus-compat
git merge main
# Run the display tests and Dev build described above before pushing/installing.
git push origin codex/feature-virtual-display-focus-compat
```

Use merge for this already shared feature branch, preserving its published
history. Do not force-push it or merge the custom patch into fork main merely
to get upstream updates. Upstream changes may require adapting the patch;
merging alone does not prove runtime compatibility. Keep using the same local
Dev signing keystore for APK updates; signing keys, APKs and runtime evidence
remain outside Git.

The local build init script mentioned above is ignored. On a new checkout,
create `build/comment-diagnosis/local-sdk.init.gradle` with the following content
only if the same installed Build Tools 35.0.0 override is needed:

```groovy
allprojects {
    afterEvaluate {
        if (plugins.hasPlugin('com.android.application')) {
            android.buildToolsVersion '35.0.0'
            android.signingConfigs.debug.storeFile = rootProject.file('build/android-user/debug.keystore')
        }
    }
}
```

Migration validation (2026-12-17): merged fork main `31b9acb8` into the
compatibility feature branch without conflicts. The merged source compiled and
all 40 selected `*Display*Test` tests passed (0 failures/errors/skips). This
migration did not rebuild/install an APK or repeat the phone publication test.
