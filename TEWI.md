# Tewi Voice · TS3 安卓独立版

基于 [ravenmsc/ts3x-client v0.12.0](https://github.com/ravenmsc/ts3x-client/tree/v0.12.0)，上游提交 `6735258fc2b22e8a6d3b615d470a1b30dea662ef`。分支 `tewi/v2`。保留 Kotlin、Compose、protocol 和内置 ts3j，手机直接通过 UDP 连接 TS3，电脑只作为通话对端。未取用官方 APK 或桌面客户端代码。保留上游许可与相关声明，原始说明可在上游标签查看。

## 安装和首次使用

使用经本机签名的 **Tewi Voice** 发布 APK，包名 `local.tewi.ts3voice`，版本 `0.12.0-tewi.3`（563），最低 Android 8.0，目标 API 35。手机上已有的同名上游版、官方客户端和本版各自保存数据。安装前请核对交付记录里的文件摘要。系统若提示安装来源权限，只需为打开该 APK 的应用临时授权。

1. 首次启动授予麦克风权限。默认语音激活，进入服务器后即可能发言。需要静音时点底部麦克风。拒绝录音后可只听，再从音频栏授权。按键说话在设置的音频区选择 PTT 并保存，回到频道后按住 PTT，松手停止。
2. 若要沿用电脑权限，先在电脑端 TS3 身份管理中选择实际使用的身份并导出 INI。通过可信的本地方式转到手机，在设置的身份区选择“导入电脑端 TS3 身份文件 (.ini)”。对照两端公开 UID，确认一致后再连接。只在需要时保留受保护的离线备份，清理传输临时副本。切勿把文件、导出串或密码发到聊天、工单或 Git。也可选择“创建独立身份”，或在没有任何身份时直接首次连接自动创建。新 UID 不继承原 UID 的服务器权限。
3. 添加服务器，输入主机名或 IP 及语音端口（默认 9987），需要密码时在手机填写。可以为每条收藏指定不同身份。若选择默认身份，首次成功连接后固定实际 UID。后续切换全局默认不会更改已绑定的收藏。要更换绑定请断开后编辑对应收藏。昵称是全局设置。同时使用电脑端时请避免重名，服务器是否允许同 UID 多端在线取决于服务端设置。
4. 点收藏的“连接”，单击频道看详情，双击加入或切换。成功切换后保存频道 ID。以后打开应用 → 点连接 → 点列表顶部“加入上次频道”。若已位于目标频道，无需第三步。目标不可见或已删除时从频道树重新选择。需要频道密码时另行输入，频道密码不会持久化。

本地凭据由 Android Keystore 保护。请保管独立的身份备份，清除数据或卸载会导致本机身份和收藏丢失。主动复制私钥或分享含密码的邀请会把秘密移出应用，默认不需要做这些操作。发言支持上游的 Opus Voice / Music，旧语音编码需单独评估。

## 从电脑迁移收藏和权限

这项功能是手动的本地迁移。它不会登录官方账号、下载云端数据或向云端回写。TeamSpeak 在[官方 OAuth 公告回复](https://community.teamspeak.com/t/myteamspeak-update-2fa-gdpr-oauth-account-deletion/62397/7)中说明授权当时仅面向其自身服务。尚未找到面向独立 Android 客户端的公开注册与收藏、身份同步接口。不要在本应用输入官方账号密码、两步验证码或恢复密钥。

1. 在官方电脑版 TS3 登录自己的 myTeamSpeak 并等待[收藏和身份同步](https://support.teamspeak.com/hc/en-us/articles/360002712518-myTeamSpeak-Sync-I-lost-my-Items-Bookmarks-Identities-etc)。打开收藏管理，查看每个服务器使用的身份。在工具 → 身份中[导出要使用的原身份](https://support.teamspeak.com/hc/en-us/articles/360002712338-How-do-I-transfer-my-Unique-Identity-ID-to-another-PC)。INI 含私钥，只经可信本地渠道转移，在手机设置中单独导入。核对公开 UID，不要只看昵称。
2. 按身份把地址整理成 UTF-8 纯文本，每行一条。可用完整域名、IP、地址加端口、方括号 IPv6 加端口，或仅含可选 port 参数的 ts3server:// 链接。可以在地址前写显示名并用一个 Tab 分隔。[格式样例](docs/bookmarks-example.txt)只含示例地址，请先替换。每批最多 200 条、64 KiB。不要把密码、私钥、INI 正文或其他个人资料混进地址表。
3. 手机收藏页点「迁移收藏」，选文本文件或粘贴地址，点「预览」。核对无效行、重复数和实际主机，选择本批原身份，再点「确认导入」。不同身份分批操作。默认只导入新收藏。若未选身份，该批收藏首次成功连接时才会记住默认身份。已存在的同地址同端口收藏默认跳过。仅当地址唯一且原来没有绑定身份时，可主动选择补绑。已绑定不同身份或重复地址需逐条检查。
4. 新收藏不会自动连接、启动监测或保存密码。服务器密码请在手机的「编辑」中单独输入。频道密码按需要在加入时输入。之前使用的服务器若保留原 UID 的授权，沿用[同一个 TS3 身份](https://support.teamspeak.com/hc/en-us/articles/360002712398-How-does-TeamSpeak-3-user-authentication-work)即可使用相应权限。权限始终以服务器为准。无法从收藏、账号名称或公开 UID 生成对应私钥。

## 后台语音和锁屏

从本机签名的 561 或 562 版升级时，直接覆盖安装，保留应用数据。不要卸载或清空存储。已有的身份、收藏、录音模式按原设置沿用。

- 首次点击连接时，Android 13 及以上可能请求通知权限。允许后，语音卡片会从连接开始出现。拒绝后仍可连接，可在应用设置的「后台语音」里重新开启应用通知和语音卡片通知。还需在手机系统允许锁屏通知。
- 连接时在应用可见的情况下启动前台服务。连接成功后可按 Home 键切换到其他应用或熄屏。卡片显示录音和声音状态，展开可看通话时长，点正文回到应用。卡片使用公共可见性，内容不含服务器、频道、成员或身份信息。没有悬浮窗。
- 语音激活模式下，点「静音」关闭本机麦克风。「关闭声音」仅关闭接收播放，不会静音自己的麦克风。「断开」结束本次 TS3 连接。
- PTT 模式下，在应用内按住发送、松开停止。通知按钮采用点按开关，点「开始说话」后持续发送，**再点「停止说话」才停止**。手机处于安全锁定状态时，开麦和开始说话需先解锁。已经在进行的通话可继续。锁屏上可静音、停止发言、控制播放、断开，具体显示取决于系统。
- 卡片提示仅收听或录音失败时，回到应用检查麦克风授权、系统麦克风总开关和其他应用占用，点「启用」或「重试」。收不到声音时也要核对播放静音和输出设备。
- 若锁屏后中断，在「后台语音」中查看系统限制，按需允许后台运行，检查手机厂商的电池和联网策略。应用不会自动修改这些设置。服务只在连接中和通话期间维持唤醒锁。持续通话会增加耗电和流量。断网、系统终止进程、强制停止或被移出服务器后，不会自动重开麦克风或绕过服务器限制。

只保留 TS3 语音和相关操作。可粘贴 ts3server:// 地址或应用生成的 ts3x:// 邀请。二维码通过本地相机扫描，不申请后台相机或录屏权限。保留收藏、独立及导入身份、频道和成员、聊天、头像、服务器组和基础在线监测。未改变原有本地数据格式。

## 在 Tewi 构建

在 PowerShell 中进入 `G:\06_Projects\Code\ts3x-client`。已配置的路径为 `E:\AndroidSDK` 和 `E:\GradleCache`。使用系统已有 JDK 17、Git 和仓库的 Gradle Wrapper 8.9，SDK Platform 35、Build Tools 34.0.0、Platform-Tools 37.0.3。脚本只在运行时设置环境变量，默认开启上游支持的 Google Maven Central 镜像。若专用缓存中存在两项预取依赖（Groovy、Bouncy Castle）且 SHA-256 一致，会直接读取它们。没有该缓存时仍使用声明的网络仓库。

```powershell
Set-Location 'G:\06_Projects\Code\ts3x-client'
.\tools\Build-Tewi.ps1 -Task Test
.\tools\Build-Tewi.ps1 -Task Lint
.\tools\Build-Tewi.ps1 -Task Build
.\tools\Build-Tewi.ps1 -Task Sign
```

也可执行 `.\tools\Build-Tewi.ps1` 顺序完成四项。缓存齐全时可加 `-Offline`。脚本直接调用 `gradlew.bat`，自动化测试是 `:protocol:test :ts3j:test :app:testDebugUnitTest`，Lint 是 `:app:lintDebug :app:lintRelease`，编译是 `:app:assembleDebug :app:assembleRelease`。安装用文件为 `app\build\outputs\apk\release\Tewi-Voice.apk`。不要把 unsigned 文件用于安装。debug 包另有 .beta 后缀。

首次签名在 `E:\AndroidSDK\.android\tewi-signing` 生成本地 PKCS12 密钥，随机口令由当前 Windows 用户的 DPAPI 保护。已存在目录但材料不全时脚本会停下，以免意外更换签名。后续覆盖升级需相同签名，请在重装系统或清理 SDK 前妥善备份签名材料和可恢复的凭据。仅复制 DPAPI 文件到另一台电脑通常不能解密。安装密钥与 TS3 身份相互独立，均不随源码交付。

## 通知测试

仅在独立调试包 local.tewi.ts3voice.beta 上使用。调试夹具调用真实服务和通知，内存模拟连接、输入和输出状态，不打开网络或录音设备。测试前应在隔离实例中允许调试包的麦克风和通知权限。ADB 需明确选择目标实例。示例命令里的 SERIAL 和时长按需替换。

~~~powershell
adb -s SERIAL shell am instrument -w -e holdMs 20000 local.tewi.ts3voice.beta/com.morsen.ts3xclient.ProbeInstrumentation
~~~

调试程序会依次检查连接中、麦克风、播放、PTT、重连、旧命令和清理。出现 background hold 后可切到桌面检查通知。成功时返回 result=PASS 和 destroyed=2。发布包不含该入口。

## 范围

主界面提供简体中文资源，部分上游动态文案及高级页面仍为英文。独立签名无法通过上游安装包升级，已关闭上游自动更新提示。真机验收状态和操作见 [DEVICE-CHECKS.md](DEVICE-CHECKS.md)。
