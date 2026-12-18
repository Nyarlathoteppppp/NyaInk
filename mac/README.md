# NyaInk 的 Mac 端

用 Python 3.9 以上版本启动。服务只依赖标准库。以下命令都从仓库根目录执行。

## 在讯飞上安装和打开 NyaInk

需要 Android SDK Platform Tools 中的 [adb](https://developer.android.com/tools/adb)，以及允许调试和安装的系统。用数据线连接一台 XF-E97。只查询系统登记的应用版本时运行以下命令。

```sh
export PATH="$ANDROID_HOME/platform-tools:$PATH"
python3 mac/nyaink_install.py --check
```

要安装并打开已构建的 `build/NyaInk-debug.apk`，运行 `python3 mac/nyaink_install.py`。它按 USB 连接选择讯飞设备，保留同签名应用的数据，等系统确认安装后再启动并核对主界面。不会修改默认桌面、开机图或休眠图。

这台 T1B 的 2.1.2 固件在应用查询时返回 `not support command`。流式安装失败，非流式安装在读取文件状态时中止。USB 文件传输成功只说明 APK 已经存入文件夹。

## 查看实机当前画面

用 USB 连接一台 XF-E97，确保 `adb devices -l` 能看到它。关闭已有的 USB 投屏会话，在仓库根目录运行以下命令。

```sh
python3 mac/nyaink_screen.py
```

工具通过原厂 USB 同屏服务读取一张 JPEG，写到被 Git 忽略的 `private/output/`，并打印文件路径。它只在 Mac 的回环地址接收数据。收图或等待超时后会请求停止投屏，清理本次 USB 转发。已有转发占用同屏端口时会退出。工具不发送触控，不需要在平板装 APK。

实测 XF-E97 的 R_2.1.2 可在休眠状态下直接读到 825 × 1200 画面。原厂同屏返回系统画面，无法反映墨水屏的物理残影。截图可能带有账户信息，分享前先查看内容。

## USB 导入原厂书架

讯飞 T1B 可通过 USB 数据线直接将文件传到原厂「讯飞阅读」，无需在设备安装 NyaInk 或启动 Wi-Fi 服务。仅此工具需要可选的 USB 依赖。

```sh
python3 -m venv build/usb-venv
source build/usb-venv/bin/activate
python3 -m pip install pyusb libusb-package
python3 mac/nyaink_usb.py status
python3 mac/nyaink_usb.py send "$HOME/Downloads/示例.pdf"
```

`status` 显示型号、电量和存储空间。`send` 会将 PDF、TXT、EPUB 或 MOBI 放进「讯飞阅读」，将 DOCX 放进「office文档」，传完读回比对。同名且内容一致时跳过，内容不同时保留原文件。传输时请关闭其他正在使用该设备的 MTP 客户端。

### 准备签名页的休眠背景

将竖版图片放到项目的 `private/startup.png`。使用 JDK 11+ 和上面的 USB 环境，从仓库根目录运行下面两条命令。

```sh
python3 scripts/boot-screen.py --t1
python3 mac/nyaink_usb.py stage-sleep
```

第一条命令从开机画面导出 825 × 1200 的 `build/T1/sleep.png`。第二条只把这份 PNG 传到共享存储顶层，文件名为 `.sleep.png`。传完重新打开 MTP 会话并按文件名读回比对。已有同名图片时不会覆盖。

1. 在 R_2.1.2 上，点桌面右上角的齿轮，选择「全部设置 → 签名设置」。USB 数据线可以保持连接。[T1B 手册第 76 页](https://download.iflyink.com/智能笔记本黑色版T1B使用手册.pdf#page=76)介绍了锁屏签名功能。
2. 等背景加载完。若仍是原图，或有需要保留的签名，请直接退出。2.2.0 保存时会先尝试删除旧签名，再生成整屏图，即使后面保存失败也可能丢失旧签名。
3. 若已显示目标背景且无需保留签名，点画面中下方的「修改签名」，等一秒，不落笔点「取消」右侧的「确定」。2.2.0 的确认键有防连点处理。退出设置，短按电源键核对休眠图。

共享存储图片是编辑页的输入。系统在保存时另存整屏结果，单独传图不会立即切换休眠画面。R_2.1.2 实测传图后仍显示原厂灯塔，在签名页无笔保存后，两次休眠均显示目标图片，两张投屏截图逐字节一致。此操作仅更换休眠图。

### 通过原厂文档和书架收发任务

#### 在平板输入问题，让 Mac 上的 Codex 回答

1. 在 T1B R_2.1.2 打开「笔记 → 写作 → 插入 → 文本」，用屏幕键盘输入问题。只需一页，不用手写笔。
2. 点「分享 → WPS → 选中提问页 → 导出至 WPS」。实测点「分享」时平板需要联网。WPS 自动弹出使用须知时，DOCX 已保存在「office文档」，无需接受须知即可通过 USB 读回。
3. 用数据线连接 Mac，在上面准备好的 USB 环境中执行以下命令。Mac 需已安装并登录 [Codex CLI](#可选的-codex-问答)。

```sh
python3 mac/nyaink_usb.py sync --choose --codex
```

输入刚导出的 DOCX 编号。列表只显示文件名，直接回车取消，编号无效时也不会读取正文。选定后，核对终端显示的问题和工作目录，确认无误再输入 `yes`。回答完成后，程序会将 TXT 写入「讯飞阅读」并读回比对。

这条流程已在 R_2.1.2 实机走通。测试页输入 `825+1200`，Mac 上的 Codex 回答 `2025`，`NyaInk-回复-2.txt` 经 USB 写入并读回。文件名中的数字是本次任务编号。

程序只读取 DOCX 正文文字，无法从图片、批注或手写笔迹提取问题。对于「日期_分享_…」命名的导出文档，若首个非空段落居中且内容与文件名里的日期相同，程序会跳过该标题。只有标题的文档不会生成任务。

#### 使用固定模板或指定文件名

也可以在 Mac 准备一份名为 `NyaInk-提问.docx` 的普通 Word 文档，正文只写一个问题。省略 `--choose` 和 `--docx` 时，`sync` 默认读取这份文档。

```sh
python3 mac/nyaink_usb.py send 'NyaInk-提问.docx'
python3 mac/nyaink_usb.py sync
```

R_2.1.2 的文档入口是「更多阅读 → 文档」。如果笔记导出或另存时生成了新名称，可以先列出 `office文档` 顶层的 DOCX 文件名，再指定一份同步。

```sh
python3 mac/nyaink_usb.py list-docx
python3 mac/nyaink_usb.py sync --docx '阅读笔记_分享_2026_12_18_10_00_00.docx'
```

将示例文件名换成列表里的实际名称。`--docx` 和 `--choose` 只能选一个。列文件时只读元数据，`sync` 只取指定文档。同一文件的正文保持不变时沿用原任务，改写正文或改用其他文件名会创建新任务。

任务 1 的首次回复存为 `NyaInk-回复-1.txt`。如果在 Mac 上用 `update` 修订这条回复，再次同步会在书架新增 `NyaInk-回复-1-v2.txt`，原件保留。后续修订依次编号，内容与最新版相同时跳过。普通 `send` 仍然拒绝覆盖同名文件。

不加 `--codex` 时，`sync` 只使用本地队列。手动回答固定模板里的问题时，将下面的 1 替换为刚刚显示的编号。

```sh
python3 mac/nyaink.py update 1 done '这是本次问题的回复。'
python3 mac/nyaink_usb.py sync
```

固定模板也可用 `python3 mac/nyaink_usb.py sync --codex` 发起问答。若传输中断，保留原问题，重新连接后运行 `sync` 取回已完成的回答。之前用 `--choose` 或 `--docx` 选过文件时，再次指定同一份文档。

[T1B 手册第 71 页](https://download.iflyink.com/智能笔记本黑色版T1B使用手册.pdf#page=71)说明了 USB 导入文档的方法。[2.1.2 更新记录](https://gwapi.iflyink.com/api/getPubHistoryList.shtml?appId=T1)提到 WPS 文档编辑。实机已确认文档列表出现提问模板，书架能打开中文 TXT 回复和 PDF。尚未验证在 WPS 内编辑后原位保存。

## 连接设备

先在 Mac 上测试，默认只监听本机的 `127.0.0.1:8717`。

```sh
python3 mac/nyaink.py serve
```

连接墨水屏时，两台设备加入同一个可信 Wi-Fi。在 macOS「系统设置 → Wi-Fi → 详细信息 → TCP/IP」中找到 Mac 的 IPv4 地址。按 Ctrl+C 停止上面的服务，用自己的地址替换示例值。

```sh
python3 mac/nyaink.py serve --host 192.168.1.23 --bonjour
```

在平板上点「连接 Mac → 查找 Mac」，选择设备，核对显示的 IP 和端口，再输入 Mac 终端打印的 **24 字符配对码** 并点「保存并测试连接」。Mac 端保持终端窗口打开。指定 `--port` 可以换端口。

可选的 `--bonjour` 使用 macOS 的 `dns-sd`，只在指定 IPv4 所在的局域网接口公布服务地址和端口，不发布配对码。仅在平板打开查找窗口时搜索。选中设备只会填入地址，离开窗口即停止搜索。省略该选项或网络不支持组播时，可直接填写 `http://192.168.1.23:8717`。手动填写也支持已有的 HTTPS 服务地址。

当前使用明文 HTTP。同一配对码允许查看全部任务、读取共享书架、提交任务和上传手写图。只在可信网络使用，避免公网端口映射和共享终端日志。撤销旧配对码时先停止服务，移走数据目录中的 `token` 文件，再重新启动。

## 阅读和手写

默认数据目录为 `~/Library/Application Support/NyaInk`。可以在同一个终端中先运行 `export NYAINK_HOME="$HOME/NyaInk"` 改用其他目录。所有命令需使用同一目录。

| 文件 | 用途 |
| --- | --- |
| `books/` | 放入 PDF、UTF-8 TXT 或 Markdown，随后在墨水屏刷新书架。只列出第一层普通文件，忽略隐藏文件、子目录和符号链接。 |
| `notes/` | 每次上传生成一份独立的 PNG，可以直接用预览打开。重复上传会保留多份。 |
| `tasks.sqlite3` | 任务和最近一次更新的结果，服务重启后仍可查看。 |
| `token` | 配对码，首次启动时生成。 |

## 在 Mac 接手任务

从墨水屏提交问题后，在 Mac 打开另一个终端运行 `python3 mac/nyaink.py list` 查看编号。也可以在 Mac 上创建演示任务，走一遍完整流程。

```sh
id=$(python3 mac/nyaink.py create '整理今晚要读的论文')
python3 mac/nyaink.py list
python3 mac/nyaink.py show "$id"
python3 mac/nyaink.py update "$id" running '正在核对参考文献'
printf '先读方法章节。\n再对照附录的消融实验。' | python3 mac/nyaink.py update "$id" done
```

在墨水屏刷新任务列表即可查看变化。可用状态为 `queued`、`running`、`done`、`failed`。`show` 返回 JSON，`update` 可从标准输入读取多行结果，方便在本机手动接入其他工具。每次更新替换上一条结果。

### 可选的 Codex 问答

在已安装并登录 Codex CLI 的 Mac 上，进入允许 Codex 读取的项目目录，使用脚本的绝对路径或在仓库根目录执行以下命令。将 `3` 换成列表中一条 `queued` 任务的编号。

```sh
python3 mac/nyaink.py codex 3
```

终端会显示问题和工作目录。只有手动输入 `yes` 才会启动这一次问答。问题会交给本机 Codex，回答会写入共享任务列表。确认前请检查任务内容和允许分享的资料，尤其是来自其他设备的文本。

该命令使用 [Codex CLI 非交互模式](https://learn.chatgpt.com/docs/non-interactive-mode)，显式选择只读沙箱，并通过 [CLI 选项](https://learn.chatgpt.com/docs/developer-commands?surface=cli) 忽略用户配置、关闭会话历史保存。只读沙箱仍允许读取文件，模型服务可能收到问题和读取的内容。若任务进入 `failed`，排除问题后重新运行原命令，确认后可用同一编号重试。

## 接口和测试

所有请求都带 `Authorization: Bearer <配对码>`。POST 使用 `Content-Length` 发送完整请求体。服务端仅允许通过本机 CLI 运行 Codex 和更新任务。

| 请求 | 内容 | 成功响应 |
| --- | --- | --- |
| `GET /v1/tasks` | 最近创建的任务在前 | `200`，`{"tasks":[{"id":"1","title":"问题","status":"queued","result":""}]}` |
| `POST /v1/tasks` | `{"title":"问题"}` | `201`，`{"id":"1"}` |
| `GET /v1/books` | 书架目录 | `200`，`{"books":[{"id":"…","title":"示例.pdf","format":"pdf"}]}` |
| `GET /v1/books/<id>` | 使用书架返回的 ID | `200`，文件原始内容 |
| `POST /v1/notes` | PNG 文件原始内容 | `201`，`{"id":"ink-…"}` |

```sh
python3 -m unittest discover -s mac -v
```

测试以临时数据目录和本机随机端口运行，Codex 子进程使用模拟对象，无需登录或调用模型。
USB 测试使用模拟数据，无需接入设备或安装可选依赖。
