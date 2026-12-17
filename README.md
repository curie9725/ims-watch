# IMS Watch · IMS 监控

查看 Android 手机卡 1 的 IMS 注册状态、语音和短信能力。应用在本机检测，持续异常时发出通知，恢复后留下时间记录。

An offline Android monitor for IMS registration and voice/SMS capabilities on SIM slot 1. Tested on a Galaxy S23 running Evolution X 12.4. Requires ADB setup.

## 适用范围

- 在 Galaxy S23（SM-S9110）、Evolution X 12.4（Android 17）上验证过后台采样和状态显示。最低安装版本为 Android 14（API 34）。
- 仅读取物理卡槽 1（`mPhoneId=0`）。系统需要允许应用访问 `com.android.phone/.TelephonyDebugService` 并提供对应字段。不同机型、系统或升级后的版本可能无法读取。
- IMS 状态反映系统上报的能力。它无法保证每次来电或短信都能送达。蜂窝数据正常时，IMS 也可能掉线。

## 构建与测试

需要 PowerShell 7.4+ 和 JDK 17。将 `JAVA_HOME` 指向 JDK。构建 APK 还需设置 `ANDROID_HOME` 或 `ANDROID_SDK_ROOT`，并安装 Android SDK Platform 36 和 Build Tools 36.0.0。安装到手机需要可用的 `adb`。

```powershell
git clone https://github.com/curie9725/ims-watch.git
Set-Location ims-watch
pwsh -File ./test.ps1
pwsh -File ./build.ps1
```

测试使用模拟的双卡诊断数据，覆盖状态解析、异常复查、权限错误、恢复与卡槽隔离。只运行测试时无需 Android SDK 或手机。

构建脚本直接调用 Android SDK 工具，生成 `build/IMS-Watch-debug.apk` 并验证签名。调试密钥和口令仅保存在本地 `build/debug-signing/`，不要分享或提交该目录。后续更新需使用同一密钥。自行构建的 APK 无法覆盖其他签名的同包名应用。

## 安装与授权

应用需要系统诊断和使用情况访问权限。两者授权范围较广，请先检查[清单](AndroidManifest.xml)和[诊断读取代码](src/cn/local/imswatch/Probe.java)，只给可信的构建授权。应用没有联网权限，也不申请通话记录或短信读取权限。

启用 USB 调试并授权电脑。只连接一台目标手机，在项目根目录逐行运行。如果安装失败，请停止，避免将后续权限授给已有的同包名应用。

```powershell
adb -d install -r ./build/IMS-Watch-debug.apk
adb -d shell pm grant cn.local.imswatch android.permission.DUMP
adb -d shell pm grant cn.local.imswatch android.permission.PACKAGE_USAGE_STATS
adb -d shell pm grant cn.local.imswatch android.permission.POST_NOTIFICATIONS
adb -d shell am start -n cn.local.imswatch/.MainActivity
```

打开应用后，检查「后台监控」已开启。完成授权后可拔掉 USB 线并关闭 USB 调试。手机重启后需打开一次应用才能恢复监控。

## 状态与提醒

| 显示 | 含义 |
| --- | --- |
| 已注册 | 卡 1 的 IMS 已注册。语音和短信各自显示可用、不可用或未知 |
| 未注册 | 读取到明确的未注册状态，来电或短信可能受影响 |
| 注册中 | 正在建立注册，等待下次检测 |
| 读取失败或待授权 | 诊断字段不可用或权限不足，不能据此判断掉线 |
| 飞行模式或未插卡 | 暂停异常判断 |

约每 30 秒检查一次，蜂窝服务状态变化时也会尝试复查。首次异常后约 12 秒复查，连续确认同类异常才推送提醒。点击首页检测时间可手动刷新。深度休眠时检测可能延迟，短时掉线可能漏记。

应用使用前台服务，状态通知与异常提醒可分别设置。关闭「后台监控」可停止检测。应用不会切换网络、拨号或发送短信。

## 数据与排障

程序在内存中处理电话服务诊断输出，提取首卡的 `mImsMmTelRegistrationState` 及 `mMmTelCapabilities` 中的语音和短信标志。本机只保留最近的状态、监控设置和最多 100 条状态变化记录。可在应用内清空记录。

如果一直显示读取失败，先核对系统是否支持相应权限和字段。可在监控开启时检查应用自身的状态摘要。

```powershell
adb -d shell dumpsys activity service cn.local.imswatch/.Watch
```

反馈问题时请提供机型、系统版本和界面提示，避免上传完整电话服务诊断、日志、号码或设备标识。

## 许可证

Copyright © 2026 curie9725. 本项目采用 [GNU General Public License v3.0](LICENSE)（`GPL-3.0-only`）。
