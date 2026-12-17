# NyaInk

针对讯飞 T1B（XF-E97）设计的黑白 Android 桌面与 Mac 伴侣。可以先按普通应用打开，是否允许安装和设置默认桌面取决于设备固件。项目不包含刷机程序，也不会自动改默认桌面。

## 能做什么

- **桌面**　显示日期和静态山景，打开任务、书架、手写或设备上已有的应用。
- **任务**　在墨水屏提问，在 Mac 查看和接手。Mac 端可手动回填结果，或在本机确认后交给只读 Codex。仅处理 NyaInk 队列中的任务。
- **书架**　从系统文件选择器导入，或从 Mac 下载 PDF、UTF-8 TXT 和 Markdown 源文。文件保留在应用内，记录阅读位置。
- **手写**　支持手指和触笔，多页离线保存，可撤销和擦除。点「发送到 Mac」只发送当前页 PNG。

## 从源码运行

使用 JDK 11 或兼容版本、Android SDK Platform 34、Build Tools 34.0.0 与 zip。脚本直接调用 Android SDK，首次构建会创建本地调试签名。APK 支持 Android 8.0 及以上。

```sh
export ANDROID_HOME="$HOME/Library/Android/sdk"
./scripts/build.sh
python3 -m unittest discover -s mac -v
python3 mac/nyaink.py serve
```

在允许安装应用的测试设备上安装 `build/NyaInk-debug.apk`。初次启动可离线试用手写和本地书架。卸载会清除离线数据。调试签名仅用于开发，勿用于正式分发。

## 与 Mac 配对

默认服务只监听本机。要连接实机，在可信 Wi-Fi 下用 Mac 的局域网地址启动服务，例如 `python3 mac/nyaink.py serve --host 192.168.1.23`。在「连接 Mac」填入 `http://192.168.1.23:8717` 和终端显示的配对码。服务使用明文 HTTP，不要开放到公网。

[Mac 端使用说明](mac/README.md) 包含书架目录、任务命令、Codex 接入和测试方法。Mac 端只依赖 Python 3.9+ 标准库，调用 Codex 时需要另装 Codex CLI。

## 验证状态

目标设备的 USB 产品名为 IFLYTEK AINOTE 9.7，设备代号 XF-E97，报告固件为 XFDXUT197E_R_2.1.2。能通过 ADB 枚举设备，普通系统属性查询受限。当前为开发预览版，应用安装、默认桌面、翻页键、触笔压感及墨水屏刷新仍待实机验收。
