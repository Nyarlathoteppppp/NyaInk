# Android 9 休眠图资源实验

**实测的 Android 9 模拟器拒绝安装调试签名的动态 RRO。** 普通测试应用可安装，同一调试证书签名的覆盖包被系统拒绝，提示 `must be signed with the platform certificate`。未验证启用、停用或讯飞实机效果。两份产物仅用于本地构建检查。

讯飞 2.2.0 固件的系统资源表中有 `android:drawable/black_sleep`，厂商静态覆盖包也含同名灯塔图。此实验只为该名称提供一张图片。尚未确认 2.1.2 的资源和实际选图逻辑。

使用主项目的 Android SDK 和调试签名，准备本地 `private/startup.png`，在仓库根目录执行以下命令。

```sh
./scripts/build-sleep-overlay.sh
./scripts/build-sleep-overlay.sh io.nyaink.sleepfixture
```

第一条生成目标为 `android` 的 `build/T1/NyaInk-sleep.apk`，第二条生成目标为测试应用的 `build/T1/fixture-overlay.apk`。两者均原样包含本地图片，脚本不连接设备。
