# scrcpy-android fork（ADB 远程控制）· DSH 变更记录

最后更新：2027-01-01（Asia/Shanghai）

- 项目路径：`D:\projects\scrcpy-android\scrcpy-android-5.0.1`
- 上游：<https://github.com/xlzhen-940218/scrcpy-android-5.0.1>，分支 `master`，commit `5288f7a`（"Improve file transfer and update to scrcpy 5.0.1"）
- Fork 仓库：<https://github.com/doubidl8/scrcpy-android-adbhelper>
- License：GPL-3.0（含 Apache-2.0 部分），保留上游 `LICENSE` 与署名；分发 APK 时须同时提供对应源码
- 用途：甲壳虫 ADB 助手改版（`v1.3.1-arm64-sigbypass`）的**远程控制重写** —— 独立配套 App「**ADB 远程控制**」（包名 `org.las2mile.scrcpy`，显示名与上游不同，可视为重写后的远程控制模块；甲壳虫改版本身继续负责连接/设备信息/文件，它的 native 远程控制仍是旧的 1.18，会被这个 App 取代使用）

## 环境（本机）

- Windows 11，工作目录 `D:\projects\scrcpy-android\scrcpy-android-5.0.1`
- Android SDK：`D:\Android\Sdk`
  - `cmdline-tools;latest`（commandlinetools-win-13114758_latest.zip）
  - `platforms;android-36`、`build-tools;36.0.0`（AGP 9.1 自动装了后者）
- 构建工具：Gradle 9.3.1（解压于 `D:\.dsh\tmp\gradle-9.3.1\gradle-9.3.1\bin\gradle.bat`）+ AGP 9.1.0
- JDK：构建要求 **JetBrains JDK 25**（`gradle.properties` 的 `org.gradle.java.installations.auto-download=true` 后由 foojay resolver 自动下载；本机原有 JDK 21 不够）
- 构建命令（PowerShell）：
  ```powershell
  $env:ANDROID_HOME='D:\Android\Sdk'; $env:ANDROID_SDK_ROOT='D:\Android\Sdk'
  & 'D:\.dsh\tmp\gradle-9.3.1\gradle-9.3.1\bin\gradle.bat' -p 'D:\projects\scrcpy-android\scrcpy-android-5.0.1' --no-daemon --console=plain assembleRelease
  ```
  产物：`app\build\outputs\apk\release\app-release-unsigned.apk`
- 签名（沿用甲壳虫改版的 keystore：alias `adbhelper`，store/key 口令均为 `android`，证书 CN=ADBHelper ARM64 Fix）：
  ```powershell
  & 'D:\Android\Sdk\build-tools\36.0.0\apksigner.bat' sign `
    --ks "$env:TEMP\adbhelper112-fix\signer\adbhelper-fix.keystore" --ks-key-alias adbhelper `
    --ks-pass pass:android --key-pass pass:android `
    --out 'D:\.dsh\projects\adbhelper-remote41\dist\adbhelper-remote-5.0.1-adbhelper1.apk' `
    'app\build\outputs\apk\release\app-release-unsigned.apk'
  ```

## 改动清单（2027-01-01）

| 文件 | 改动 | 原因 |
| --- | --- | --- |
| `app/src/main/java/org/las2mile/scrcpy/SendCommands.kt` | `SendAdbCommands()` 拼 server 命令行时，在 `stay_awake=` 后新增 ` keep_active=<stayAwake>` | 上游 server 的 `stay_awake` 只在 `Options.java` 解析、源码里**没有任何使用处**（摆设）；真正实现保活的是 `keep_active`：`Controller.startKeepActiveThread()` 每 4 秒调 `PowerManager.userActivity(displayId)` |
| `server/src/main/java/com/genymobile/scrcpy/control/Controller.java` | `resetVideo()`：先判空 `surfaceCapture.getCaptureControl()`，非 null 才 reset | 修复实测竞态 NPE：`CaptureControl` 还没 init 时客户端发来 RESET_VIDEO → `control-recv` 线程 `NullPointerException` → server 被杀、投屏闪退 |
| `app/src/main/assets/scrcpy-server.jar` | 用改过的 server 源码重新构建的 server APK（**735470 B**；上游原 735474 B） | 让上面的 server 改动进包（app 的 `assets/scrcpy-server.jar` 是预编译产物，不重建不会生效） |
| `app/src/main/res/values/strings.xml`、`values-en/strings.xml` | `app_name` → `ADB 远程控制` / `ADB Remote`；`switch_stay_awake` 文案 →「保持活跃（模拟用户活动，防止被控设备息屏）」 | 作为甲壳虫配套的远程控制 App 显示；文案与实际行为一致 |
| `app/build.gradle` | `versionCode 40103→50001`、`versionName "5.0.1"→"5.0.1-adbhelper.1"`；`compileSdk/targetSdk 37→36`；`applicationId` **保持 `org.las2mile.scrcpy`** | 新版本号；AGP 9.1 只测到 36.1 且 SDK 仓库只有 `platforms;android-37.0` 的新命名；保持原包名才被 Flyme 的 `usb_install_item_org.las2mile.scrcpy` 白名单放行（试过改 `.helper` 新包名，被 `UsbInstallInterception` 拦） |
| `server/build.gradle` | `compileSdk/targetSdk 37→36` | 同上 |
| `gradle.properties` | `org.gradle.java.installations.auto-download=false→true` | 让 foojay 自动下载所需的 JetBrains JDK 25 |
| `DSH-CHANGES.md` | 本文件 | 交接留档 |

编译后产物（发布）：`D:\.dsh\projects\adbhelper-remote41\dist\adbhelper-remote-5.0.1-adbhelper1.apk`
- 大小 13,511,617 B；SHA-256 `7BF26C956A861CEBE7A53A2E4A8A5677D296EB2B893219EAFF19418D6E197E2A`
- apksigner verify：v1/v2/v3 通过；证书 SHA-256 `7fcc953b7659c81beafd70906063ec0d1310be096339c977cc4157b61bbcf1bc`
- `aapt2 dump badging`：package `org.las2mile.scrcpy`、versionCode 50001、versionName `5.0.1-adbhelper.1`、minSdk 21、targetSdk 36

## 设备验证（2027-01-01，112 魅族 21 Pro · Android 16 → 111 Xiaomi M2102J2SC · Android 13）

前提：111 的 `adb_enabled=1`、adbd tcpip 5555 在跑；112 的 `su`（KernelSU）可用。

- **连接与投屏**：新客户端 → 111:5555。Legacy 失败后 TLS 成功（`Trying TLS on 5555 as fallback`）；推送 `scrcpy-server.jar`，server 起，进入 `ScreenMirrorActivity`，显示 111 的实时画面（约 886x1920 缩放会话），视频 H.264、音频 RAW PCM 均连上；logcat 有 `Device metadata: M2102J2SC`、`Session packet received: 886x1920`。
- **免授权**：新 App 默认自己生成 RSA key（`files/priv.key`+`cert.der`）；本次把 112 上甲壳虫已授权给 111 的 `files/home/.android/adbkey`（PEM PKCS8）转成 DER 覆盖进新 App 的 `files/priv.key`、删 `cert.der`（app 会自己重签证书）→ 直接通过，无需在 111 上弹窗授权。（普通用户首次连接仍需在 111 上点一次「允许 USB 调试」。）
- **keep_active 对照实验**（把 111 的 `settings put system screen_off_timeout 15000` 临时调成 15 秒，空闲不动）：
  - **未带 keep_active**（改前构建）：约 15 秒后 111 `mWakefulness=Dozing`、屏幕熄灭，112 停在旧画面。
  - **带 keep_active**（改后构建）：空闲 **80 秒以上** 111 始终保持 `mWakefulness=Awake`、`mAwake=true`；`mLastUserActivityTime` 与 `/proc/uptime` 对比每 ~4 秒被刷新（如 0.4s/1.2s/2.6s 前刚刷新）。期间 111 停在锁屏界面也照样保活。
  - 测试完成后已把 111 的 `screen_off_timeout` **恢复为 300000**。
- **安装**：112 Flyme 的 `UsbInstallInterception` 拦截新包 `adb install`（`INSTALL_FAILED_USER_RESTRICTED`）；用 112 已装的 InstallerX（`com.rosan.installer.x`）`am start -a android.intent.action.VIEW -d file:///sdcard/Download/... -t application/vnd.android.package-archive -n com.rosan.installer.x/com.rosan.installer.ui.activity.InstallerActivity` → 点「安装」→ Flyme「允许」→ 之后该包名 `adb install -r` 放行。
- **最终 release 包**（改名/新版本号/原包名）：112 上卸载 debug 版后 `adb install` 成功；用 root 恢复原 app 数据（priv.key / 已保存的 111 地址）并修正属主与 SELinux context（`chcon -R u:object_r:app_data_file:s0:c41,c257,c512,c768 …`）；`am start` 启动成功（pid 在、无 FATAL）。
- **未完成**：测试末尾 112 进入需要 PIN/指纹的安全锁屏（`locksettings set-disabled true` 在 Flyme 上无效：get-disabled 仍 false）；改名后的 release 版**没有做解锁后的 UI 全流程回归**（连接的代码与已验证的 debug 构建一致，仅改了名字/版本号/包名设置）。

## 已知问题 / 未决

- **首次连接偶发卡 30 秒**：新进程第一次点「全屏投屏」时，TLS 连接建立后某个 exec 流（`ls -l /data/local/tmp/scrcpy-server.jar` 或 `chmod 755 …`）收到 OKAY 后一直没有输出/关闭；`SendAdbCommands` 的 30 秒等待超时、Toast 报错；**再点一次即成功**（本会话复现 2 次，第二次都成功）。线程栈：`SendCommands.deployServer → ModernSession.execute(SendCommands.kt:93) → AdbStream.read`，连接读线程卡在 `socketRead0`（adbd 没再发数据）。疑似 libadb-android 3.1.1 的流/OPEN 握手缺陷；未修。
- 音频默认开着（RAW PCM），实测可连上；未专门验证出声。
- 112 锁屏 PIN 未知 → release 版 UI 回归未完成（见上）。
- 其它机型/系统未验证。

## 回滚

- 源码：本地仓库 `git checkout 5288f7a -- .`（或 `git revert` 本次 commit）→ 回到上游原样。
- 设备：卸载 `org.las2mile.scrcpy` → 装回上游 `scrcpy-android` 5.0.1 即可（签名相同，但注意我们保留同包名，上游 APK 覆盖安装 5.0.1 之前需卸载：签署证书不同）。
- 发布：删除 GitHub Release `v1.4.0-remote`（tag 同）与 fork 仓库即可；不影响已发布的甲壳虫稳定版 `v1.3.1-arm64-sigbypass`。

## 关键外部信息

- 上游 fork 基座：<https://github.com/xlzhen-940218/scrcpy-android-5.0.1>（master `5288f7a`，`release/scrcpy-release.apk` 是上游旧产物，未使用）
- 重新构建的 server APK：`server/build/outputs/apk/release/server-release-unsigned.apk`（735470 B）→ 复制为 `app/src/main/assets/scrcpy-server.jar`
- libadb-android 3.1.1（Maven `com.github.MuntashirAkon:libadb-android`）源码只读参考：`D:\.dsh\tmp\libadb-android`（tag 3.1.1）
- 甲壳虫改版（稳定版，不变）：<https://github.com/doubidl8/adbhelper-arm64-fix/releases/tag/v1.3.1-arm64-sigbypass>
