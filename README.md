# NyaInk

针对讯飞 T1B（XF-E97）设计的黑白 Android 桌面与 Mac 伴侣。可以先按普通应用打开，是否允许安装和设置默认桌面取决于设备固件。项目不包含刷机程序，也不会自动改默认桌面。

## 能做什么

- **桌面**　显示时钟、日期、电量和一周日历。读过书后出现「续读」。四个入口分别打开任务、书架、手写和应用。右上角可连接 Mac。
- **应用**　可打开有启动入口的应用，查看应用信息，向系统提交安装 APK 或卸载普通应用的请求。安装权限和最终确认由 Android 管理。此功能需要先装好 NyaInk。
- **任务**　在墨水屏提问，在 Mac 查看和接手。Mac 端可手动回填结果，或在本机确认后交给只读 Codex。仅处理 NyaInk 队列中的任务。
- **书架**　从系统文件选择器导入，或从 Mac 下载 PDF、UTF-8 TXT 和 Markdown 源文。文件保留在应用内，记录阅读位置。
- **手写**　支持手指和触笔，多页离线保存，可撤销和擦除。点「发送到 Mac」只发送当前页 PNG。
- **原厂系统**　通过 [USB 工具](mac/README.md#usb-导入原厂书架) 导入书籍或 DOCX。Mac 可以从选定的 DOCX 正文读取问题，把任务回复送回「讯飞阅读」，无需安装 APK。

## 从源码运行

使用 JDK 11 或兼容版本、Android SDK Platform 34、Build Tools 34.0.0 与 zip。脚本直接调用 Android SDK，首次构建会创建本地调试签名。APK 支持 Android 8.0 及以上。

```sh
export ANDROID_HOME="$HOME/Library/Android/sdk"
./scripts/build.sh
python3 -m unittest discover -s mac -v
python3 mac/nyaink.py serve
```

在允许安装应用的测试设备上安装 `build/NyaInk-debug.apk`。讯飞 XF-E97 可使用 [Mac 安装工具](mac/README.md#在讯飞上安装和打开-nyaink) 分别查询和安装。初次启动可离线试用手写和本地书架。卸载会清除离线数据。调试签名仅用于开发，勿用于正式分发。

## 桌面、启动图和休眠图

在允许更改主屏幕的设备上，从「应用 → 默认桌面」选择 NyaInk。想保留原有桌面时，Android 8 和 9 还可以勾选「应用 → 开机打开 NyaInk」。开关默认关闭。勾选后只在收到开机完成通知时启动一次，按 Home 仍回到系统选定的桌面。Android 10 起有[后台启动限制](https://developer.android.com/guide/components/activities/background-starts)，不显示此选项。

运行 `./scripts/build.sh` 时可提供下列本地素材。三项都可省略。`private/` 和 `build/` 已被 Git 忽略，但打出的 APK 包含所选原图和称呼，分享前请留意。

- `private/owner.txt` 的第一行用作桌面问候语中的称呼。
- `private/mascot.png` 用作时钟右侧的插画，建议用白底、近正方形的图片。
- `private/startup.png` 用作竖版启动图。首次创建桌面时全屏等比显示，轻触可跳过，等待 2.5 秒自动进入。未放图片时直接进入桌面。

系统启动图单独打包，竖屏 825 × 1200，循环显示一张静态图。两个命令都只在本地生成文件。

| 命令 | 文件 | 格式 |
| --- | --- | --- |
| `python3 scripts/boot-screen.py --t1` | `build/T1/bootanimation.zip` 和 `build/T1/sleep.png` | 按 T1 官方 2.2.0 包的目录结构，1 fps，16 位 RGB555 BMP。另存同一帧为休眠背景 PNG。需要 JDK 11+ |
| `python3 scripts/boot-screen.py` | `build/bootanimation.zip` | [Android 9 通用布局](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-9.0.0_r61/cmds/bootanimation/FORMAT.md)，2 fps，保留 PNG |

这些 ZIP 仅含显示资源，不能当作系统升级包安装。安装 NyaInk APK 不会替换系统开机动画或通电时的厂商标志。

**休眠图**　官方 2.2.0 固件的「签名设置」会先查找共享存储顶层的 `.sleep.png` 作为背景。签名页保存的整屏图优先于默认灯塔图。可用 [USB 工具放入背景](mac/README.md#准备签名页的休眠背景)，无需安装 NyaInk。R_2.1.2 实机已在「全部设置 → 签名设置」中无笔保存，并通过 [USB 同屏截图](mac/README.md#查看实机当前画面)确认两次休眠都显示目标图片。[资源覆盖实验](sleep-overlay/README.md)走的是另一条路径，不能覆盖已保存的整屏图。

## 与 Mac 配对

默认服务只监听本机。要连接实机，在可信 Wi-Fi 下用 Mac 的局域网地址启动服务，例如 `python3 mac/nyaink.py serve --host 192.168.1.23 --bonjour`。在「连接 Mac → 查找 Mac」选择设备，核对地址后填入终端显示的配对码。也可手动填入 `http://192.168.1.23:8717`。服务使用明文 HTTP，不要开放到公网。

[Mac 端使用说明](mac/README.md) 包含书架目录、任务命令、Codex 接入和测试方法。Mac 端只依赖 Python 3.9+ 标准库，调用 Codex 时需要另装 Codex CLI。

## 验证状态

- **Android 9 模拟器**　逻辑分辨率 825 × 1200。验证了无图启动、带图启动、轻触跳过、自动进入桌面和从书架返回。临时系统镜像分别显示了 PNG 和 T1 格式的 BMP。在系统设置的「默认应用 → 主屏幕应用」中选定 NyaInk 并等设置保存后，两次重启均自动进入桌面。
- **讯飞实机**　XF-E97 的「全部设置」显示 R_2.1.2。0.1.4 的 APK 已经通过 MTP 存入设备，标准 ADB 安装失败。设备显示解锁确认页，确认后返回 `Unlock operation is not allowed`。已回到 Android，未刷写系统。NyaInk 尚未装入实机，默认桌面、系统开机图、翻页键、压感和墨水刷新仍待验收。
- **USB 任务**　已用实机「笔记 → 写作」输入问题并导出 DOCX，Mac 端按编号选中文档，调用 Codex 并把 TXT 回复送回书架。实机已打开该回复，文件也已读回比对。[操作步骤](mac/README.md#通过原厂文档和书架收发任务)适用于原厂桌面，需要 USB 连接。另已验证手动回填和重复同步。
- **固件范围**　[官网 T1B 下载页](https://iflyink.com/#/downloads/firmware?device=t1b) 本次提供 XFDXUT197E_R_2.2.0。已离线还原并核对这版原厂 Recovery。未取得 2.1.2 同版包，也未验证无法启动时的整机恢复路径。见 [XF-E97 安装与恢复记录](docs/xf-e97.md)。
