# NyaInk 的 Mac 端

用 Python 3.9 以上版本启动。服务只依赖标准库。以下命令都从仓库根目录执行。

## 在讯飞上安装和打开 NyaInk

需要 Android SDK Platform Tools 中的 [adb](https://developer.android.com/tools/adb)，以及允许调试和安装的系统。用数据线连接一台 XF-E97。只查询系统登记的应用版本时运行以下命令。

```sh
export PATH="$ANDROID_HOME/platform-tools:$PATH"
python3 mac/nyaink_install.py --check
```

要安装并打开已构建的 `build/NyaInk-debug.apk`，运行 `python3 mac/nyaink_install.py`。它按 USB 连接选择讯飞设备，保留同签名应用的数据，等系统确认安装后再启动并核对主界面。不会修改默认桌面、开机图或休眠图。

这台 T1B 的 2.1.2 固件拒绝了常规 ADB 安装和应用查询，返回 `not support command`。这种情况下工具无法确认安装状态。USB 文件传输成功只说明 APK 已经存入文件夹。

## USB 导入原厂书架

讯飞 T1B 可通过 USB 数据线直接将文件传到原厂「讯飞阅读」，无需在设备安装 NyaInk 或启动 Wi-Fi 服务。仅此工具需要可选的 USB 依赖。

```sh
python3 -m venv build/usb-venv
source build/usb-venv/bin/activate
python3 -m pip install pyusb libusb-package
python3 mac/nyaink_usb.py status
python3 mac/nyaink_usb.py send "$HOME/Downloads/示例.pdf"
```

`status` 显示型号、电量和存储空间。`send` 每次把一份 PDF、TXT、EPUB 或 MOBI 放进「讯飞阅读」顶层，传完读回比对。同名且内容一致时跳过，内容不同时保留原文件并提示改名。传输时请关闭其他正在使用该设备的 MTP 客户端。

## 连接设备

先在 Mac 上测试，默认只监听本机的 `127.0.0.1:8717`。

```sh
python3 mac/nyaink.py serve
```

连接墨水屏时，两台设备加入同一个可信 Wi-Fi。在 macOS「系统设置 → Wi-Fi → 详细信息 → TCP/IP」中找到 Mac 的 IPv4 地址。按 Ctrl+C 停止上面的服务，用自己的地址替换示例值。

```sh
python3 mac/nyaink.py serve --host 192.168.1.23
```

在 NyaInk 中填入 `http://192.168.1.23:8717` 和终端打印的 **24 字符配对码**。保持终端窗口打开。指定 `--port` 可以换端口，指定 `--host 0.0.0.0` 会监听所有 IPv4 网卡，设备上仍要使用 Mac 的具体 IP。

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

该命令使用 [Codex CLI 非交互模式](https://learn.chatgpt.com/docs/non-interactive-mode)，显式选择只读沙箱，并通过 [CLI 选项](https://learn.chatgpt.com/docs/developer-commands?surface=cli) 忽略用户配置、关闭会话历史保存。只读沙箱仍允许读取文件，模型服务可能收到问题和读取的内容。执行失败后在 Mac 终端查看原因，排除问题后可用 `update 3 queued` 将任务放回队列。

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
