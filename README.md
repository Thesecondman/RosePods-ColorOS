# RosePods ColorOS

连接事件驱动的 LSPosed 模块，适配 ROSE OpenFeel 和 CERAMICS-U。CERAMICS-U 的回连弹窗、通知电量和三档直达按钮已在 ColorOS 16.1 实测。当前源码版本为 v0.1.5。

v0.1.1 修复 ColorOS 16.1 上两个子进程被跳过的问题。快速设备连接卡片在 `com.heytap.accessory:ui` 绘制，耳机详情在 `com.heytap.mydevices:cards` 运行。首次启用或重新安装后需重载相关宿主。

v0.1.2 在 ColorOS 16.1 的系统蓝牙设备详情加入「降噪模式」。进入「设置 → 蓝牙」，点 `ROSE Ceramics U` 右侧的「ⓘ」，再点「降噪模式」。

v0.1.5 在连接 OpenFeel 或 CERAMICS-U 时显示一条静默通知，汇总当前连接的耳机电量。CERAMICS-U 连接后读取一次降噪模式，读不到时尝试切到降噪一次。耳机确认模式后，展开通知即可直达其他三档。最后一副断开时通知自动撤下。

## 安装和验证

1. 在已安装兼容框架的设备上安装 APK，并在 LSPosed 中启用模块。模块使用现代 API 102，作用域为 `com.android.bluetooth`、`com.heytap.accessory`、`com.heytap.mydevices`、`com.oplus.wirelesssettings`。
2. 重启手机使框架加载模块。用系统蓝牙配对耳机，解锁后开盖回连。每副耳机在一次连接中只应显示一张原生卡片。
3. 在系统蓝牙设置的 CERAMICS-U 详情页打开「降噪模式」，逐一验证降噪、普通、通透和抗风噪。点击后应先出现等待状态，耳机回读结果与选项一致后才确认。
4. 分别验证单耳、关盖断连、息屏回连和两副耳机交替连接。断开后，`adb logcat -s RosePodsColorOS` 可检查连接会话释放。模块 APK 没有 Activity、Service、Provider 或清单注册的 Receiver。

OpenFeel 优先显示 Android 已有的电量。短时探测只会向匹配的 BLE 服务发送读请求。该服务和左／右／盒字段仍待按实机固件确认，无法取得的电量显示未知。回连卡片使用源码绘制的耳机示意图。

## 运行方式

蓝牙宿主识别 A2DP、耳麦和 LE Audio 连接状态。每副目标耳机分别维护连接状态，断开最后一个音频配置后释放对应资源。短时电量读取和模式切换使用单次超时。没有目标耳机时，模块只保留系统蓝牙进程内的连接监听，不启动应用进程、定时查询、持续扫描或唤醒锁。

## 构建

需要 JDK 17 和 Android SDK 36。配置 `ANDROID_HOME` 或 `local.properties` 中的 SDK 后运行 `gradlew.bat :app:assembleDebug :app:testDebugUnitTest`，调试 APK 位于 `app/build/outputs/apk/debug/`。Windows 下如果 Gradle 测试进程无法加载类，构建目录和 Gradle 缓存可改用英文路径。libxposed API 仅用于编译，运行时由框架提供。离线构建可用 `-Prosepods.apiJar=绝对路径` 指定 API 102 的 `classes.jar`。

## 许可证与致谢

源代码按 [GPL-3.0-only](LICENSE) 提供。快速设备连接弹窗、ColorOS 电量接入和「我的设备」入口包含来自 HuaweiPods ColorOS 的改编。感谢 RosePods 和 IRDecoyFlare 提供公开协议参考。逐文件来源、作者、固定提交和构建组件许可证见 [NOTICE](NOTICE)。

分发修改版时请保留版权和许可证声明，并注明修改及日期。发布 APK 时，请按 GPL 第 6 节向接收者提供该 APK 对应的完整源码与构建文件。

作者不懂计算机，也不懂互联网，压根就是外行人士，这个项目统统使用AI进行构建……若本项目有不合规或冒犯之处，欢迎通过 Issue 告知，也请按相关规则处理。
