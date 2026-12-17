---
type: wiki
tags:
  - orca
  - network
created: 2026-12-16
updated: 2026-12-17
---

# Orca 远程连接方案（Tailcat + OpenTailcat）

离开电脑后，可以用 Android 手机通过移动网络查看 Orca 会话、跟进任务或操作终端。电脑和手机不必连同一个 Wi-Fi，也不用在路由器上把 Orca 端口开放到公网。

首次使用时，先用 OpenTailcat 连到电脑上的 Tailcat 网关，再用 Orca Mobile 配对这台电脑。**以后只需先连网关，再打开 Orca Mobile 选择电脑。**

```mermaid
flowchart LR
    subgraph phone["Android 手机"]
        M["Orca Mobile"] -->|按应用分流| V["OpenTailcat"]
    end
    subgraph host["运行 Orca 的电脑"]
        T["Tailcat 出口节点"] -->|局域网地址| O["Orca 桌面端"]
    end
    V -->|直连或 DERP 中继| T
```

## 开始前

| 设备 | 安装 | 用途 |
|---|---|---|
| Windows、macOS 或 Linux 电脑 | [Orca 桌面端](https://orca.dev/) 和 [Tailcat](https://github.com/tailscale/tailcat#install) | 运行会话，同时作为手机的网络出口 |
| Android 手机 | [OpenTailcat 中文白名单版](https://github.com/deskid/OpenTailcat/releases/download/v1.8.5-zh.1/OpenTailcat-1.8.5-zh-CN-universal-release.apk) 和 [Orca Mobile](https://orca.dev/download/android) | 建立 VPN，访问电脑上的 Orca |

本文将 Tailcat 和 Orca 装在同一台电脑上。远程使用期间，电脑要保持开机、联网、唤醒，两个程序都要持续运行。

**先确认允许共享网络出口。** 本文的出口节点允许持有网关令牌的人访问电脑能到达的其他服务。手机端的应用名单限制哪些应用走 VPN，无法限制网关端口。若只获准开放 Orca 单个服务，请勿使用此配置。[OpenTailcat 项目](https://github.com/OmarAlaaeldein/OpenTailcat)仍将客户端标为开发预览版，不建议用于敏感流量。

## 获取白名单版

[直接下载 Android APK](https://github.com/deskid/OpenTailcat/releases/download/v1.8.5-zh.1/OpenTailcat-1.8.5-zh-CN-universal-release.apk) ｜ [下载完整离线包](https://github.com/deskid/OpenTailcat/releases/download/v1.8.5-zh.1/Orca-OpenTailcat-1.8.5-zh-CN.zip) ｜ [GitHub 发布页](https://github.com/deskid/OpenTailcat/releases/tag/v1.8.5-zh.1)

本指南使用 [deskid 的中文白名单版](https://github.com/deskid/OpenTailcat)，基于 [OpenTailcat 1.8.5](https://github.com/OmarAlaaeldein/OpenTailcat/releases/tag/v1.8.5) 修改。手机可以直接安装上面的 APK。离线包还包含安装指南和校验文件。上游原版使用排除列表，勾选含义相反。

- 文件名为 `OpenTailcat-1.8.5-zh-CN-universal-release.apk`，支持 Android 8.0 及以上的 ARM64 和 x86_64 设备。
- 安装前核对 SHA-256。Windows 用 PowerShell 的 `Get-FileHash 文件名.apk`，macOS 用 `shasum -a 256 文件名.apk`，Linux 用 `sha256sum 文件名.apk`。把文件名换成上面的完整名称，与可信来源提供的值比对。

```text
9cec9b1716008fa6364831312010ceaad7af4e0621760e39c7d87b7a54b7c9d4
```

改版使用开发证书签名，和原版共用包名 `com.tailcat.vpn`。如果手机提示签名冲突，先确认能重新取得网关令牌，再决定是否卸载原版。卸载会清除应用数据。安装后打开「设置 → 应用」，确认页面写着「只有选中的应用使用 VPN」。

## 首次设置

### 1. 在电脑上启动 Tailcat 网关

打开 Orca 桌面端。在终端或 PowerShell 中运行 `tailcat version`，确认可以调用 Tailcat。若 Windows 下载的是独立可执行文件，可以在文件所在目录将命令中的 `tailcat` 换成 `.\tailcat.exe`。

首次创建网关时，给它取一个未使用的名称。下文以 `orca` 为例。持久密钥和固定中继区域便于以后复用同一个网关地址。[Tailcat 密钥管理](https://github.com/tailscale/tailcat#key-management)

```shell
tailcat genkey --key=orca --fixed-region
tailcat serve --key=orca exit-node
```

找到启动输出中 `Server listening` 后面以 `tc` 开头的完整令牌。用可信方式传到自己的手机，保留终端窗口。**下次启动只运行第二条命令**。如果已有可用的 Tailcat 出口节点，直接复用它的令牌。

### 2. 在手机上连接网关

1. 打开 OpenTailcat，在网关列表选择「添加网关」（Add another gateway）。
2. 粘贴刚才的 `tc…` 令牌，给网关取一个便于辨认的名字并保存。手机使用连接模式（Connect），无需开启「共享此手机」（Share）。
3. 打开「设置 → 应用」，搜索 `Orca` 或 `dev.orca.app`，**只勾选 Orca**。OpenTailcat 会自动包含自身。其他应用继续使用手机原有网络。若 Android 开启了「阻止未使用 VPN 的连接」，未选应用将无法联网。[Android 按应用配置 VPN](https://developer.android.com/develop/connectivity/vpn#per-app)

如果看到「选中的应用绕过 VPN」，说明你使用的是[排除列表版](https://github.com/OmarAlaaeldein/OpenTailcat/blob/5fbf8f6e61d58f2154dad4812de1d3cdacb0b83d/README.md#client-mode)。此时勾选 Orca 会让它绕过隧道。请先核对安装包。

回到首页，选中刚才保存的网关，点击连接圆环。首次连接时按系统提示授权 VPN。看到「已连接」后继续。直连（P2P）和中继（DERP）都可以使用。**每次改动应用名单后，断开并重连 VPN。**

### 3. 在电脑上选择 Orca 地址

打开 Orca 的「设置 → 移动端」（Settings → Mobile），选择「局域网」（LAN 或 Local only）。即使手机使用蜂窝网络，也选这一项。OpenTailcat 会把请求送到电脑，由电脑上的 Tailcat 访问 Orca。

在「此电脑的地址」里选择电脑当前使用的 Wi-Fi 或以太网 IPv4 地址。若有多个候选地址，可按下表核对。

| 电脑系统 | 查找 IPv4 地址 |
|---|---|
| Windows | 运行 `ipconfig`，查看当前联网的无线或以太网适配器下的 IPv4 地址 |
| macOS | 打开「系统设置 → 网络」，选择当前连接，在「详细信息 → TCP/IP」查看 IP 地址 |
| Linux | 运行 `ip -4 addr show scope global`，查看当前联网网卡的 `inet` 地址，去掉末尾的 `/数字` |

例如，电脑地址是 `192.168.1.23`，Orca 监听端口是 `6768`，那么手机的目标就是 `192.168.1.23:6768`。请用自己的地址和实际端口。不要填 `127.0.0.1`，它在手机上指向手机自身。

### 4. 在手机上配对 Orca

在电脑的「移动端」页面点「生成二维码」。打开 **Orca Mobile → 配对电脑（Pair）**，扫码或选择「粘贴配对码」。进入这台电脑，打开一个正在使用的工作区。

两份凭据各有用途。**`tc…` 令牌交给 OpenTailcat，Orca 配对码交给 Orca Mobile**。配对会授予手机访问文件、终端和会话的权限。不要把任一凭据放进共享文档、截图或代码仓库。[Orca 手机配对说明](https://orca.dev/docs/mobile#pairing)

## 电脑重启后自动恢复

**桌面版要同时启动 Tailcat 和 Orca。** Windows 和 macOS 下文配置的是开机后首次登录时启动。停在登录界面时，手机无法使用桌面会话。Linux 如需无人登录也能连接，可选下方的服务端方案。

先完成一次手动连接。在电脑旁操作，按 Ctrl+C 结束前台 Tailcat，再配置后台启动。始终使用创建密钥的账号。下文用 `orca` 作密钥名，如果取了其他名字，请同步替换。启动命令只运行 `serve`，不要重复生成密钥，也不要把 `tc…` 写进启动参数。

### Windows

1. 固定 `tailcat.exe` 的存放位置。在「任务计划程序」选择「创建任务」，命名为 `Orca Tailcat`，选择当前用户和「只在用户登录时运行」。
2. 在「触发器」选择「登录时」，指定当前用户。在「操作」选择「启动程序」，浏览选择 `tailcat.exe`。在「添加参数」填 `serve --key=orca exit-node`。
3. 在「设置」取消运行时长上限，启用失败后重启，已有实例运行时不启动新实例。笔记本如需电池供电时运行，核对「条件」里的电源限制。保存后右键任务，选择「运行」。
4. 按 Win+R，输入 `shell:startup`，在打开的文件夹放入 Orca 桌面应用的快捷方式。[Windows 登录启动说明](https://support.microsoft.com/en-gb/windows/experience/startup-boot/configure-startup-applications-in-windows)

检查任务状态为「正在运行」。取消时先结束并禁用该任务，再移除 Orca 快捷方式。

### macOS

在「系统设置 → 通用 → 登录项与扩展」的「登录时打开」中添加 Orca。[Apple 登录项说明](https://support.apple.com/guide/mac-help/open-items-automatically-when-you-log-in-mh15189/mac)

在终端执行 `command -v tailcat`，确认输出为可执行文件的绝对路径。下面的命令自动填入这个路径，创建当前用户的 [LaunchAgent](https://developer.apple.com/library/archive/documentation/MacOSX/Conceptual/BPSystemStartup/Chapters/CreatingLaunchdJobs.html)。仅首次配置时运行，若同名文件已存在请先检查旧配置。

```bash
mkdir -p "$HOME/Library/LaunchAgents"
plist="$HOME/Library/LaunchAgents/local.orca.tailcat.plist"
bin="$(command -v tailcat)"
if [ -x "$bin" ] && [ ! -e "$plist" ]; then
  cat > "$plist" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<plist version="1.0">
<dict>
  <key>Label</key><string>local.orca.tailcat</string>
  <key>ProgramArguments</key>
  <array>
    <string>$bin</string><string>serve</string>
    <string>--key=orca</string><string>exit-node</string>
  </array>
  <key>RunAtLoad</key><true/>
  <key>KeepAlive</key><true/>
</dict>
</plist>
EOF
  plutil -lint "$plist" && launchctl bootstrap "gui/$(id -u)" "$plist"
fi
launchctl print "gui/$(id -u)/local.orca.tailcat" | grep 'state ='
```

看到 `state = running` 表示进程正在运行。取消时执行 `launchctl bootout "gui/$(id -u)/local.orca.tailcat"`，移走上面的 plist 文件，并从登录项移除 Orca。

### Linux（systemd）

先用 `command -v tailcat` 查出绝对路径。创建目录 `mkdir -p ~/.config/systemd/user`，将以下内容保存到 `~/.config/systemd/user/orca-tailcat.service`，替换示例路径。关闭标准输出和错误输出，防止启动令牌进入系统日志。

```ini
[Unit]
Description=Tailcat gateway for Orca

[Service]
ExecStart=/usr/local/bin/tailcat serve --key=orca exit-node
Restart=on-failure
RestartSec=10
StandardOutput=null
StandardError=null

[Install]
WantedBy=default.target
```

```bash
systemctl --user daemon-reload
systemctl --user enable --now orca-tailcat.service
systemctl --user is-active orca-tailcat.service
```

输出 `active` 后，选择一种 Orca 启动方式。

- **使用桌面会话**。在桌面环境的「启动应用程序」中添加 Orca，登录后自动打开。
- **无人登录也要可用**。使用独立的 [Orca Server](https://orca.dev/docs/remote-servers)，不要同时启动同一配置的桌面端。在允许长期运行用户服务的主机上，执行 `loginctl enable-linger "$USER"`，再执行 `orca-ide serve service install --port 6768` 和 `orca-ide serve service status`。用 `orca-ide pair --mobile --address 192.168.1.23` 生成手机配对码，替换为实际主机地址。手机连接的是服务端会话。[systemd 开机启动用户服务](https://www.freedesktop.org/software/systemd/man/latest/loginctl.html)

取消网关自启动用 `systemctl --user disable --now orca-tailcat.service`。如安装了 Orca Server，可用 `orca-ide serve service uninstall` 卸载服务。用户驻留设置影响该账号的全部用户服务，恢复前先确认其他服务没有依赖它。

### 验收自启动

保存工作并重启电脑。桌面版登录原账号，服务端方案保持无人登录。不要手动打开 Orca 或执行 Tailcat 命令。手机使用移动数据，连接原网关，打开配对的主机，按下节验证实时输出。若电脑地址变化，先更新手机保存的地址。

## 离开电脑前，做一次跨网测试

1. 关闭手机 Wi-Fi，确认手机正在使用移动数据。重新连接 OpenTailcat。
2. 从 Orca Mobile 打开电脑上的一个空闲终端。在电脑的同一终端输入 `echo orca-check-123`，将数字换成临时选的值。
3. 确认手机能看到新输出。在没有其他任务依赖该 VPN 时，断开 OpenTailcat，再次改变数字并执行命令。
4. 观察手机能否继续实时更新。若断开后停止更新，重连后又能看到最新输出，就验证了这条路径。若断开后仍实时更新，检查 Orca 是否启用了 Relay 或另有可达路径。

## 日常使用与排查

| 现象 | 处理方法 |
|---|---|
| 电脑重启后网关无响应 | 检查是否已经登录原账号、自动任务是否运行、可执行文件路径是否变化。未配置自启动时，打开 Orca 并手动运行 `tailcat serve --key=orca exit-node` |
| VPN 已连接，Orca 仍离线 | 先核对应用列表的勾选含义并重连 VPN。再核对电脑 IP 和 Orca 端口，确认 Orca 在所选地址上监听，且防火墙允许该连接 |
| 电脑换网后连不上 | 重新查电脑的 IPv4，在 Orca Mobile 主机卡片「⋯ → 编辑主机 → 地址」更新 `IP:端口`。仅地址变化时可以保留配对 |
| 二维码无效或过期 | 从电脑「设置 → 移动端」重新生成手机配对码。确认扫描的是手机配对码，避开应用下载码和桌面客户端访问链接 |
| 其他应用也走了电脑网络或无法联网 | 核对允许列表、排除列表及 Android 的「阻止未使用 VPN 的连接」设置。更改分流后重连 |

**换手机时**，在新手机导入可信保存的网关令牌，再单独配对 Orca。旧手机不再使用时，从电脑的「移动端」设置撤销其授权。

**手机丢失或令牌泄露时**，分别处理两层权限。在电脑上[撤销 Orca 手机授权](https://orca.dev/docs/mobile#revoke-a-phone-or-respond-to-a-lost-device)。若网关令牌也有泄露风险，停止旧出口节点，用新名称创建新密钥并启动网关，只向可信设备分发新令牌。使用旧密钥重启会让旧令牌继续有效。
