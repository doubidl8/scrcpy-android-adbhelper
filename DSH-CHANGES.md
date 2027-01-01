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

---

# 2027-01-01 02:55 更新：真正替换甲壳虫内的远程控制（嵌入版，单 APK）

用户澄清：不是要独立 App，而是「把甲壳虫里的 scrcpy 换成最新版」。于是把 5.0.1 客户端**嵌入甲壳虫改版 APK**，甲壳虫远程控制面板点「连接」直接启动新实现（`EmbedRemoteActivity`），旧的 1.18 客户端不再被调用。

## 新增/改动的 fork 代码

- 新包 `app/src/main/java/com/didjdk/adbhelper/embed/`：
  - `EmbedEngine.kt`：由 `Scrcpy.kt`（Service）改写的纯类（构造传 Context，去掉 Binder/Service/stopSelf），连接/解码/控制/keep-active 逻辑不变。由 `D:\.dsh\projects\adbhelper-remote41\tools\make_embed_engine.py` 生成。
  - `EmbedRemoteActivity.kt`：**纯代码 UI**（FrameLayout + SurfaceView + 触摸→`engine.touchevent`）的 Activity，不依赖任何 layout/字符串资源（这样才能塞进甲壳虫的资源表）。流程：读 h0 的 Intent extras → `resolveSerial()` → `SendCommands.SendAdbCommands(...)` 部署 server（5.0.1，keep_active=true）→ `EmbedEngine.start(...)` → 等 socket → `applyLayout()` 按远端分辨率等比缩放 SurfaceView（`loadNewRotation` 里再调）。
- `AdbKeyManager.getKeyPair()`：嵌入模式下优先读甲壳虫自己的 `files/home/.android/adbkey`（PEM PKCS8 → DER 私钥 → 自签证书），复用目标机已授权的 key（免重新授权）；读不到回退原逻辑（自生成 priv.key）。
- `SendCommands.kt`：去掉 8 处 `R.string.*` 调用（甲壳虫的资源表里没有 fork 的 string id），改字面量错误信息。

## 甲壳虫改版 APK 的改法（apktool 2.11.1，基于已发布的 v1.3.1-arm64-sigbypass APK）

- 解码目录：`D:\.dsh\projects\adbhelper-remote41\keywork\ah_decoded`
- `AndroidManifest.xml`：新增
  `<activity android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden" android:name="com.didjdk.adbhelper.embed.EmbedRemoteActivity" android:theme="@style/j"/>`
- `smali/c/c/a/v3/p.smali`：h0「连接」按钮的 Runnable 里
  `const-class v3, Lcom/didjdk/adbhelper/RemoteActivity;` → `const-class v3, Lcom/didjdk/adbhelper/embed/EmbedRemoteActivity;`
  （旧 `RemoteActivity.smali` 原样保留、不调用；h0 的其它 lambda 也不执行）
- `apktool.yml`：`versionCode 17→18`，`versionName 1.3.1→1.4.0`
- `assets/scrcpy_server`：替换为 fork 重建的 **5.0.1 server**（735,470 B）
- `lib/`：保持改版的 libadbhelper.so（sigbypass ret 补丁）
- apktool `b` 重建后（`keywork/ah_built.apk`），`tools/embed_pack.py` 再把 fork `app-debug.apk` 的 classes.dex..classes9.dex 作为 **classes2.dex..classes10.dex** 加入（共 10 个 dex；我们的 embed 类在 fork 的 classes.dex 即新包的 classes2.dex 里）。assets 同时替换为 5.0.1 server。
- 用同一 keystore/apksigner 签名 → 最终 `D:\.dsh\projects\adbhelper-remote41\dist\adbhelper-1.4.0-arm64-scrcpy501.apk`

## 实测（112 魅族 21 Pro → 111 Xiaomi M2102J2SC，2027-01-01 02:39–02:52）

1. 甲壳虫 ConnectActivity 输入 `11.1.1.111` → 连接 → 已连接2个设备 → 点 M2102J2SC 卡片 → 远程控制 tab → 点「连接」。
2. logcat：`EmbedRemote: intent extra: ADB = adb -t 2 `（**不是地址而是命令前缀**）→ `get-serialno output: 11.1.1.111:5555` → `SendAdbCommands res=0 err=null` → `socket wait ok=true` → 焦点 = `com.didjdk.adbhelper/com.didjdk.adbhelper.embed.EmbedRemoteActivity`。
3. screencap 显示 111 的 B 站 Minecraft 视频（1080x2340 / 2340x1080 随目标旋转），MediaCodec avc 解码正常。
4. keep_active：111 `screen_off_timeout=15000`，空闲 30s → `mWakefulness=Awake`；`mLastUserActivityTime` 与 uptime 对比：t0 0.6s、+15s 0.0s、+30s 3.2s → 持续被刷新。测完已恢复 111 `screen_off_timeout=300000`。
5. 点镜像区域无异常/不崩（未逐一验证按键效果）。

## 嵌入版踩坑

- **SurfaceView 不能设背景**：第一版给 `SurfaceView.setBackgroundColor(Color.BLACK)` → 解码正常、SF BLAST 层有 2352x1088 buffer，但 screencap 纯黑。去掉 SurfaceView 的背景（黑底只设父 FrameLayout）→ 画面正常。
- h0 的 extras：`ADB` = `"adb -t 2 "`（命令前缀）；`bitRate` 是 **String** `"12000000"`（用 getIntExtra 会有 ClassCastException 警告并回退默认值）；`maxSize`=0（原始分辨率，不传 max_size）；`stayAwake` extra 默认 false——嵌入版固定用 `KEEP_ACTIVE=true`。
- 地址解析：`ProcessBuilder(filesDir/adb, -t, 2, get-serialno)`（HOME/TMPDIR 设为 filesDir/home…），必须在 app 进程里跑（同 uid）连 app 自己的 adb server。**坑**：若 5037 上是 root 起的 adb server（如测试时 `su -c ./adb` 手动起的），app 的子进程连不上会自己另起一个空 server（"daemon not running; starting now"）。处理：`su -c ./adb kill-server` → force-stop app → 重启，让 app 自己起 adb64。
- apktool 重建后 classes.dex 重新生成（大小略变 1.84MB），资源 id 等由 apktool 保持。

## 未决/限制（嵌入版）

- 仅验证了 远程控制→连接→镜像显示→保活→点击不崩；甲壳虫旧远程控制的「全屏显示/熄屏控制/兼容模式/导航栏位置」等 UI 选项未接入（嵌入版用固定参数：h264、bitrate=12M（读 extras）、原始分辨率、无音频、控制开、一直保活）。全屏 immersive 已做。
- 嵌入版只支持 Wi-Fi ADB（通过 get-serialno 解析 host:port）；USB OTG 场景 serial 不是 host:port 会解析失败。
- 旧版远程控制（1.18）的类仍在 dex 中但不再被调用。
- libadb 首次连接偶发 30s 超时的问题同为 SendAdbCommands，可能存在。

---

# 2027-01-01 03:05 更新：音频 + 设置项接入 + 部署自愈

- **部署改为甲壳虫自己的 adb CLI**：`ProcessBuilder(files/adb, -t N, get-serialno / push / shell …)`，不再用 libadb 的 `SendAdbCommands`（libadb 首次连接偶发挂 30s，绕开）。
- **server 以 setsid 脱离 adb 会话启动**（`setsid sh -c '<cmd> >/data/local/tmp/scrcpy501_server.log 2>&1' &`）；数据面是 client 直连 `111:7007`。起因：`adb64` 在起 server 后 ~1.5s 会消失（112 logcat 同刻有 `libadbmdns_linu … avc denied bind … app=com.didjdk.adbhelper`），导致 adb shell 流断 → server 被杀。
- **自愈**：SharedPreferences `embed_remote` 记 `serial:<prefix>`；`get-serialno` 失败（transport 丢失）时 `files/adb start-server` + `connect <saved>`，之后一律 `-s <serial>`。
- **音频**：默认开启，`audio=true audio_codec=raw`。实测 Audio Codec ID `0x00726177` 收到、dumpsys audio 见本 app `AudioTrack state:started usage=USAGE_MEDIA`。h0 页面没有音频开关 → 默认开。
- **设置项接入**：
  - `fullScreen` → immersive / 普通（读 extra）
  - `keepAspectRatio`（画面比例）→ 等比居中 / 拉伸铺满
  - `navigation`（0 悬浮 / 1 底部 / 2 不显示）→ 代码创建的 3 键导航条（返回/主页/多任务 → sendKeyevent BACK/HOME/APP_SWITCH）；默认 0 悬浮已验证可见
  - `turnScreenOff`（熄屏控制）→ 收到首个 session packet 后 `engine.setDisplayPower(false)`；退出时 `setDisplayPower(true)`+`KEYCODE_WAKEUP` 还原（避免与 server 启动时 powerOn 抢顺序）
  - `bitRate` / `maxSize` 传给 server；`COMPATIBLE_MODE`（旧版=截图轮询兼容模式）**未实现**。
- **server 修改**：`Controller.startKeepActiveThread()` 在 `keepDisplayPowerOff` 为真时跳过 `userActivity`（否则熄屏后又被 keep_active 唤醒）；`keepDisplayPowerOff` 改 volatile。
- **实测**（112→111）：点「连接」→ options `fullScreen=true turnScreenOff=true …` → server 起、All sockets connected、Audio Codec ID 0x00726177、AudioTrack started；截图见右侧悬浮导航条「返回/主页/多任务」、状态栏隐藏（fullScreen immersive）。
- **熄屏控制：2027-01-01 03:08 补测，实际已生效（此前「未生效」为误判，已更正）**：在甲壳虫设置页勾「熄屏控制」→ 点「连接」后，111 的 `dumpsys SurfaceFlinger --displays` 于 03:07:55 从 `powerMode=On` 变为 `powerMode=Off`，每秒采样持续 Off 30 秒以上（03:07:55 → 03:08:25，整个连接期间）；同时 112 上镜像画面仍在刷新（3 张相隔截图哈希各不相同，见下图），说明关屏的同时投屏不断。退出远程控制（Back）后 111 `powerMode` 恢复 `On`（CleanUp restore），112 设置里「熄屏控制」开关已还原 false。
  - 误判原因：当时用 `dumpsys power` 的 `mWakefulness=Awake` 与 `screencap` 2.67MB 有画面来判「没熄屏」。但 SurfaceControl.setDisplayPowerMode 直接改 SurfaceFlinger 的显示电源模式，**不会同步 PowerManager 的 wakefulness**；screencap 走 SurfaceFlinger 抓帧，面板断电时也能截到内容；`dumpsys display` 的 `mScreenState` 同样仍是 ON。**判据应看 `dumpsys SurfaceFlinger --displays | grep powerMode`**。
  - 证据截图：`D:\.dsh\projects\adbhelper-remote41\shots\verify_offset_112_c.png`（关屏期间 112 镜像仍在显示 111 的 B 站视频画面）。
  - 安装验证：112 上 base.apk 的 SHA-256 = `9BF4FEF0896BE01F71B55419F7A9209E58E804F1DE113BF0F995BE1C610E0E13`，与 release/dist 一致 → 结论对本 release 包有效，无需重打包。
- 最终包：`adbhelper-1.4.0-arm64-scrcpy501.apk`，16,738,247 B，SHA-256 `9BF4FEF0896BE01F71B55419F7A9209E58E804F1DE113BF0F995BE1C610E0E13`；server asset 735,482 B（keepActive 修复后重建）。

---

# 2027-01-01 15:45 更新：v1.4.1 — 修复 Android 13/MIUI（111）启动约 6 秒后闪退

- **现象**：v1.4.0 在 111（Xiaomi M2102J2SC，Android 13 / MIUI OS1.0.4.0）上启动后显示 ConnectActivity 约 6 秒就自己退出（无 Java 崩溃栈；logcat 是 `I/Process: Process is going to kill itself!` → `at com.didjdk.adbhelper.ConnectActivity.onDestroy(Native Method)` → SIGKILL）。112（Android 16）正常。
- **根因**（111 有 root，用 su 查进程/日志 + strace）：
  - app 启动后原生层会解出一个 9463 B 的 helper `files/c.apk`（每次启动写、退出后删），然后执行 `CLASSPATH=/data/user/0/com.didjdk.adbhelper/files/c.apk app_process ./ com.didjdk.adbhelper.Check <base.apk>`。
  - `Check`（BuildConfig.APPLICATION_ID=`com.didjdk.checksign`，dex 仅 3.8 KB）读 base.apk 的 `AndroidManifest.xml` 证书链，把证书 DER 的 **SHA1 大写指纹**打到 stdout（`toCharsString`）。
  - 我们改版证书 SHA1 = `AB6D8A4C3A0BD765E1A5CA38AA79706472842A4D`（CN=ADBHelper ARM64 Fix）；官方 = `FC93BD774657D41804E2D8846AA60476A2FFB0F9`。Android 13 这条路径会比对指纹：不匹配 → 原生层 finish → `ConnectActivity.onDestroy` → `Process.killProcess`（看起来就是闪退）。
  - 之前 sigbypass 的 `libadbhelper.so` 0x1dd80 `ret`（`b.s.m.s(String)`）只让 112（Android 16）这条路不再校验；111 上 Check 仍会跑，所以 v1.4.0 在 111 必闪退。
  - 实锤实验：启动窗口内用 root 把 `files/c.apk` 换成「`toCharsString` 固定返回官方指纹 `FC93…`」的版本（2884 B）→ 111 上 app 不再退出（正常存活、ConnectActivity 前台）；换回原版又在 ~1.3 秒后 onDestroy。
- **修复（v1.4.1，versionCode 19 / versionName 1.4.1）**：
  - 新增 `app/src/main/java/com/didjdk/adbhelper/embed/SignFix.kt`：`SignFix.install(ctx)` 起一个 daemon 线程（15ms 轮询 `files/c.apk`），文件长度 == 9463 连续两次 → 用 `assets/c_fix`（2884 B，patched c.apk）覆盖之；文件被删后再次出现也会再换。
  - `assets/c_fix`：由 apktool 反编译原 c.apk，只把 `Check.toCharsString` 末尾改成 `const-string v3, "FC93BD774657D41804E2D8846AA60476A2FFB0F9"` 再 rebuild（输出官方指纹；其它类/逻辑原样）。
  - 甲壳虫 smali `MyApplication.onCreate()`（loadLibrary 之后）插入 `invoke-static {p0}, Lcom/didjdk/adbhelper/embed/SignFix;->install(Landroid/content/Context;)V`；`tools/embed_pack.py` 额外把 fork 的 `assets/c_fix` 写进最终 APK。
  - `apktool.yml` versionCode 18→19、versionName 1.4.0→1.4.1；其余功能与 1.4.0 相同（音频 / 全屏 / 比例 / 导航栏 / 熄屏控制 / 自愈）。
- **构建**：gradle assembleDebug（同前）→ apktool b ah_decoded → `tools/embed_pack.py` → apksigner（同一 keystore，v1/v2/v3 通过，证书 SHA-256 `7fcc953b…`）。
- **产物**：`D:\.dsh\projects\adbhelper-remote41\dist\adbhelper-1.4.1-arm64-scrcpy501.apk`，16,742,401 B，SHA-256 `8848B6A7ED657036A79328D3139C300CADFEBFB32C68AFF5263CDADD8DA8660D`。
- **111 实测**（`adb install -r`，无需 root 脚本）：启动 → logcat `EmbedSignFix: patched Check helper installed (2884 bytes)` → `Calling main entry com.didjdk.adbhelper.Check` 后无 onDestroy / has died，进程存活、ConnectActivity 前台；连续两次启动（15:44:43 装完、15:45:19 恢复 prefs 后）均如此。112 本轮离线未回归（112 上该 watcher 只是把 c.apk 换成打印官方指纹的版本，预期无影响）。
- 排查期间在 111 上做过 `pm clear com.didjdk.adbhelper`（试验前已 tar 备份 `D:\.dsh\projects\adbhelper-remote41\backup_111_didjdk_20270101.tar`）；之后已把 shared_prefs（sign / verify_code / history 等）与 files/sign 还原；/data/local/tmp 实验脚本与临时文件已清除。
