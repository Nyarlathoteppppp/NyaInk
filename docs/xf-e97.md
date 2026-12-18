# XF-E97 安装与恢复记录

实机为讯飞 T1B，设置页显示 R_2.1.2。下面把实机、另一版官方固件和通用 Android 9 模拟器分开记录。

## 2.1.2 实机

| 操作 | 结果 |
| --- | --- |
| 在原厂签名页保存休眠图 | 两次休眠均生效。经 Fastboot 正常重启进入原厂桌面后，再次休眠的 USB 同屏 JPEG 与重启前逐字节一致，825 × 1200，166689 字节。未测物理残影。 |
| 通过 MTP 复制 APK | 重新建立会话后读回 0.1.3（3147107 字节）和 0.1.4（3159395 字节），与 Mac 一致。文件没有自动安装。 |
| 标准 ADB 安装 | 非流式安装在读取文件状态时中止。实机联网后，同一个 ADB 服务配合 Google Platform Tools 37.0.4 及 34.0.5 客户端尝试流式安装 0.1.4，均未成功。系统未返回可用于定位原因的包管理器错误码。查询应用、读取 OEM 解锁属性、打开标准开发者选项均返回 `not support command`。 |
| 本地安装入口 | 联网刷新后应用市场有一页、九项，未见导入本地安装包选项。USB 键盘的系统快捷键列表中没有浏览器和文件管理器。设备的 Wi-Fi 导入页在 Mac 上可以打开，网页选择文件时支持电子书和 Office 文档，未列 APK。 |
| 从链接下载 | Mac 临时提供网页和 APK，先在 Mac 下载并核对文件。实机原厂阅读器中，EPUB 的书内链接能往返两页，点同页的外部网页和 APK 链接未离开阅读器。PDF 的链接只唤起阅读菜单。Mac 未收到平板的 HTTP 请求。用标准 ADB 请求打开网址也被拒绝。没有进入浏览器下载或 APK 安装阶段。 |
| 标准 Fastboot 查询 | 产品、锁状态、解锁许可和完整变量查询均收到过 `unknown command`。这几个查询无法确定锁状态。 |
| 普通 Bootloader 解锁 | 实机显示 `Unlock bootloader?` 及清除数据警告。机主按键确认后，先返回 `Start unlock flow`，随后返回 `FAILED` 和 `Unlock operation is not allowed`。未成功解锁。 |
| 解锁被拒后恢复 | 常规重启和继续启动命令返回 `unknown command`，机主用电源键重启。Mac 重新识别 XF-E97，实机显示原厂笔记列表。读回休眠背景、0.1.4 APK、测试 DOCX 和回复 TXT，四份内容均与重启前一致。 |
| 原厂书架接收 Codex 答复 | 平板「写作」输入 `825+1200`，联网导出为 DOCX。Mac 从 USB 读取这份导出，调用 Codex 后送回 TXT。在实机书架打开回复，显示原问题与 `2025`。 |

本次未刷分区、未升级。启动画面和默认桌面仍由原厂系统控制。[Android 的解锁说明](https://source.android.com/docs/core/architecture/bootloader/locking_unlocking)区分设备是否支持解锁和当前是否允许解锁。成功解锁会触发数据清除。拒绝后的文件核对结果只适用于本次失败过程。

T1B 的「全部设置 → 购买耗材及售后服务」中间二维码指向「讯飞读写服务」，页面列有在线咨询。[原厂手册第一页](https://download.iflyink.com/智能笔记本黑色版T1B使用手册.pdf#page=1)标注咨询电话 400-019-9992。暂未确认厂商是否为这款零售设备提供自研 APK 测试授权或解锁服务。

## 2.2.0 原厂升级包

[讯飞下载页](https://iflyink.com/#/downloads/firmware?device=t1b)提供的 XFDXUT197E_R_2.2.0 是面向 XF-E97 的 Android 9 分块 OTA。[历史版本](https://gwapi.iflyink.com/api/getPubHistoryList.shtml?appId=T1)列出 2.1.2，但未给对应下载地址。

- **应用中心**　原厂桌面 13353 打开应用中心 1254 的 AppListActivity。它会刷新本地列表，将有启动入口且符合条件的普通第三方应用排在系统应用后。点图标会请求启动。NyaInk 声明了普通启动入口。这个列表只能说明应用装好后有机会从这里打开，不能用它证明首次安装可行。
- **用户界面**　检查 Settings 12672 和 FirmwareDownload 12552 的布局及应用声明，未找到开发者选项或 OEM 解锁开关。「检查更新」的版本号用于显示升级包信息。通用文件管理器的启动图标默认关闭，蓝牙文件传输服务的 OPP 开关为关。系统提供 APK 安装组件，未找到面向用户的本地 APK 选择入口。尚未核实动态菜单。
- **OEM 解锁**　vendor 默认属性及 Recovery 均有 `ro.oem_unlock_supported=1`。包内引导程序含解锁确认提示。仅凭这些证据，无法判断升级到 2.2.0 后是否会允许解锁。
- **恢复环境**　包内没有单列的 recovery.img。按系统自带 install-recovery.sh 指明的原厂 boot 镜像和 recovery-from-boot.p 差分，在 Mac 离线还原出的原厂 Recovery 为 33554432 字节。其 SHA-1 与脚本指定的 `e169e87630ba9a0c3595aa52a60f9f88fdbbcccc` 一致。OTA 内证书与系统 otacerts.zip 的证书一致，Recovery 的 OTA 公钥也匹配。比对范围只涵盖同一份 2.2.0 包。
- **恢复范围**　Recovery 中有通过 ADB 和 SD 卡更新的菜单文字。未验证实机菜单可达性或操作方式。[Android Recovery 会校验升级包签名](https://source.android.com/docs/core/ota/sign_builds)，不能用来安装普通 APK。尚未验证 2.1.2 能否在无法启动时接收这个包、恢复原版本或恢复整个设备。

[同代 T1 的用户记录](https://einkfans.com/d/47)提到安装第三方桌面，也提到修改系统后只进 Fastboot、整机刷回后再升级。作者没有给出与本机相同的版本和可验证的整机恢复材料。

## Android 9 模拟器验证

0.1.4 在三种配置下分别重启，检查了系统解析到的 HOME 和重启后前台 Activity。测试没有在开机后用 ADB 手动启动应用。

| 默认 HOME | 开机打开 NyaInk | 开机后的前台 |
| --- | --- | --- |
| Launcher3 | 开启 | NyaInk |
| Launcher3 | 关闭 | Launcher3 |
| NyaInk | 关闭 | NyaInk |

早期构建在取消勾选后约三秒重启时丢失过关闭状态。改为独立保存偏好后，勾选和取消勾选后立即执行重启测试，结果如上。

1. 使用 825 × 1200 的模拟器，将 Launcher3 选为默认主屏幕。正常打开已安装的 NyaInk，在「应用」里勾选开机打开。按 Home 应回到 Launcher3。重启，再分别检查默认 HOME 和前台 Activity。
2. 取消勾选，立即重复测试。预期两次默认 HOME 都为 Launcher3，开启时前台是 NyaInk，关闭时前台为 Launcher3。
3. 通过系统文件选择器安装测试 APK，确认系统授权提示，检查打开和卸载。导入两页测试 PDF，用 166、167 和 92、93 键值分别检查上下翻页。返回书架，长按删除本地副本，主页应隐藏「续读」。

模拟器不代表讯飞对安装、开机广播和按键的实际支持。设备没有安装过 NyaInk 时，以上应用内功能都无法启用。
