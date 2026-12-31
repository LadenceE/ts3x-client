# Tewi Voice · TeamSpeak 3 for Android

这是基于 [TS3X Client v0.12.0](https://github.com/ravenmsc/ts3x-client/tree/v0.12.0) 的独立 TS3 客户端。使用 Kotlin、Jetpack Compose 和随源码构建的 ts3j。手机通过 UDP 直连服务器，无需电脑中转。

- [安装、身份导入、语音卡片和构建说明](TEWI.md)
- [真机测试步骤与通话记录表](DEVICE-CHECKS.md)
- [操作速查](docs/index.html)

收藏支持为不同服务器记住各自的登录身份。主页「迁移收藏」支持[地址清单](docs/bookmarks-example.txt)与已导入的电脑身份分批绑定。官方账号登录与云同步尚不可用。默认语音激活，设置里可选择按键说话。通话期间有前台服务、通知栏和锁屏控件。调试包的模拟会话只用于测试服务与控制按钮，发布版必须连接实际的 TS3 服务器才能通话。

本项目为独立修改版。上游历史保留在 Git，许可与第三方声明见 [LICENSE](LICENSE)、[NOTICE](NOTICE) 和 [ts3j/UPSTREAM.properties](ts3j/UPSTREAM.properties)。请只在拥有使用权限的服务器上测试，不要在代码、报告或工单里提交身份私钥、导出文件和密码。
