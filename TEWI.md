# Tewi Voice · TS3 安卓独立版

基于 [ravenmsc/ts3x-client v0.12.0](https://github.com/ravenmsc/ts3x-client/tree/v0.12.0)，上游提交 `6735258fc2b22e8a6d3b615d470a1b30dea662ef`。分支 `tewi/v1`。保留 Kotlin、Compose、protocol 和内置 ts3j，手机直接通过 UDP 连接 TS3，电脑只作为通话对端。未取用官方 APK 或桌面客户端代码。原作者的 LICENSE、NOTICE 与 README 继续随源码提供。

## 安装和首次使用

使用经本机签名的 **Tewi Voice** 发布 APK，包名 `local.tewi.ts3voice`，版本 `0.12.0-tewi.1`（561），最低 Android 8.0，目标 API 35。手机上已有的同名上游版、官方客户端和本版各自保存数据。安装前请核对交付记录里的文件摘要。系统若提示安装来源权限，只需为打开该 APK 的应用临时授权。

1. 首次启动授予麦克风权限。默认语音激活，进入服务器后即可能发言。需要静音时点底部麦克风。拒绝录音后可只听，再从音频栏授权。按键说话在设置的音频区选择 PTT 并保存，回到频道后按住 PTT，松手停止。
2. 若要沿用电脑权限，先在电脑端 TS3 身份管理中选择实际使用的身份并导出 INI。通过可信的本地方式转到手机，在设置的身份区选择“导入电脑端 TS3 身份文件 (.ini)”。对照两端公开 UID，确认一致后再连接。只在需要时保留受保护的离线备份，清理传输临时副本。切勿把文件、导出串或密码发到聊天、工单或 Git。也可选择“创建独立身份”，或在没有任何身份时直接首次连接自动创建。新 UID 不继承原 UID 的服务器权限。
3. 添加服务器，输入主机名或 IP 及语音端口（默认 9987），需要密码时在手机填写。可以为每条收藏指定不同身份。若选择默认身份，首次成功连接后固定实际 UID。后续切换全局默认不会更改已绑定的收藏。要更换绑定请断开后编辑对应收藏。昵称是全局设置。同时使用电脑端时请避免重名，服务器是否允许同 UID 多端在线取决于服务端设置。
4. 点收藏的“连接”，单击频道看详情，双击加入或切换。成功切换后保存频道 ID。以后打开应用 → 点连接 → 点列表顶部“加入上次频道”。若已位于目标频道，无需第三步。目标不可见或已删除时从频道树重新选择。需要频道密码时另行输入，频道密码不会持久化。

本地凭据由 Android Keystore 保护。请保管独立的身份备份，清除数据或卸载会导致本机身份和收藏丢失。主动复制私钥或分享含密码的邀请会把秘密移出应用，默认不需要做这些操作。发言支持上游的 Opus Voice / Music，旧语音编码需单独评估。

## 在 Tewi 构建

在 PowerShell 中进入 `G:\06_Projects\Code\ts3x-client`。已配置的路径为 `E:\AndroidSDK` 和 `E:\GradleCache`。使用系统已有 JDK 17、Git 和仓库的 Gradle Wrapper 8.9，SDK Platform 35、Build Tools 34.0.0、Platform-Tools 37.0.3。脚本只在运行时设置环境变量，默认开启上游支持的 Google Maven Central 镜像。若专用缓存中存在三项预取依赖（Groovy、WebRTC、Bouncy Castle）且 SHA-256 一致，会直接读取它们。没有该缓存时仍使用声明的网络仓库。

```powershell
Set-Location 'G:\06_Projects\Code\ts3x-client'
.\tools\Build-Tewi.ps1 -Task Test
.\tools\Build-Tewi.ps1 -Task Lint
.\tools\Build-Tewi.ps1 -Task Build
.\tools\Build-Tewi.ps1 -Task Sign
```

也可执行 `.\tools\Build-Tewi.ps1` 顺序完成四项。缓存齐全时可加 `-Offline`。脚本直接调用 `gradlew.bat`，自动化测试是 `:protocol:test :ts3j:test :app:testDebugUnitTest`，Lint 是 `:app:lintDebug :app:lintRelease`，编译是 `:app:assembleDebug :app:assembleRelease`。安装用文件为 `app\build\outputs\apk\release\Tewi-Voice.apk`。不要把 unsigned 文件用于安装。debug 包另有 .beta 后缀。

首次签名在 `E:\AndroidSDK\.android\tewi-signing` 生成本地 PKCS12 密钥，随机口令由当前 Windows 用户的 DPAPI 保护。已存在目录但材料不全时脚本会停下，以免意外更换签名。后续覆盖升级需相同签名，请在重装系统或清理 SDK 前妥善备份签名材料和可恢复的凭据。仅复制 DPAPI 文件到另一台电脑通常不能解密。安装密钥与 TS3 身份相互独立，均不随源码交付。

## 范围

保留上游已有功能和语音服务。首版仅针对前台 TS3 语音。后台、锁屏、通知栏控制的专项可靠性验证留待第二版。未新增 TS6 专属功能，未重做界面。主界面提供简体中文资源，部分上游动态文案及高级页面仍为英文。独立签名无法通过上游安装包升级，故关闭上游自动更新提示。真机验收状态和操作见 [DEVICE-CHECKS.md](DEVICE-CHECKS.md)。
