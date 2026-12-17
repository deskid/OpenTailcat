---
type: wiki
tags:
  - orca
  - network
created: 2026-12-16
updated: 2026-12-17
---

# 在 Android 手机上远程连接 Mac 上的 Orca（Tailcat + OpenTailcat）

离开 Mac 后，可以用 Android 手机通过移动网络查看 Orca 会话、跟进任务或操作终端。Mac 和手机不必连同一个 Wi-Fi，也不用在路由器上把 Orca 端口开放到公网。

首次使用时，先用 OpenTailcat 连到Mac 上的 Tailcat 网关，再用 Orca Mobile 配对这台 Mac。**以后只需先连网关，再打开 Orca Mobile 选择 Mac。**

```mermaid
flowchart LR
    subgraph phone["Android 手机"]
        M["Orca Mobile"] -->|按应用分流| V["OpenTailcat"]
    end
    subgraph host["运行 Orca 的 Mac"]
        T["Tailcat 出口节点"] -->|局域网地址| O["Orca 桌面端"]
    end
    V -->|直连或 DERP 中继| T
```

## 开始前

| 设备 | 安装 | 用途 |
|---|---|---|
| Mac | [Orca 桌面端](https://orca.dev/) 和 [Tailcat](https://github.com/tailscale/tailcat#install) | 运行会话，同时作为手机的网络出口 |
| Android 手机 | [OpenTailcat 中文白名单版](https://github.com/deskid/OpenTailcat/releases/download/v1.8.5-zh.1/OpenTailcat-1.8.5-zh-CN-universal-release.apk) 和 [Orca Mobile](https://orca.dev/download/android) | 建立 VPN，访问 Mac 上的 Orca |

在同一台 Mac 上运行 Tailcat 和 Orca。远程使用期间，Mac 需要保持登录、联网和唤醒。

**先确认允许共享网络出口。** 本文的出口节点允许持有网关令牌的人访问 Mac 能到达的其他服务。手机端的应用名单限制哪些应用走 VPN，无法限制网关端口。若只获准开放 Orca 单个服务，请勿使用此配置。[OpenTailcat 项目](https://github.com/OmarAlaaeldein/OpenTailcat)仍将客户端标为开发预览版，不建议用于敏感流量。

## 获取白名单版

[直接下载 Android APK](https://github.com/deskid/OpenTailcat/releases/download/v1.8.5-zh.1/OpenTailcat-1.8.5-zh-CN-universal-release.apk) ｜ [下载完整离线包](https://github.com/deskid/OpenTailcat/releases/download/v1.8.5-zh.1/Orca-OpenTailcat-1.8.5-zh-CN.zip) ｜ [GitHub 发布页](https://github.com/deskid/OpenTailcat/releases/tag/v1.8.5-zh.1)

本指南使用 [deskid 的中文白名单版](https://github.com/deskid/OpenTailcat)，基于 [OpenTailcat 1.8.5](https://github.com/OmarAlaaeldein/OpenTailcat/releases/tag/v1.8.5) 修改。手机可以直接安装上面的 APK。离线包还包含安装指南和校验文件。上游原版使用排除列表，勾选含义相反。

- 文件名为 `OpenTailcat-1.8.5-zh-CN-universal-release.apk`，支持 Android 8.0 及以上的 ARM64 和 x86_64 设备。
在 Mac 上下载 APK 后，打开终端，进入下载目录，运行以下命令核对 SHA-256。

```bash
shasum -a 256 OpenTailcat-1.8.5-zh-CN-universal-release.apk
```

确认输出的第一列与下方一致，再将 APK 传到手机安装。

```text
9cec9b1716008fa6364831312010ceaad7af4e0621760e39c7d87b7a54b7c9d4
```

改版使用开发证书签名，和原版共用包名 `com.tailcat.vpn`。如果手机提示签名冲突，先确认能重新取得网关令牌，再决定是否卸载原版。卸载会清除应用数据。安装后打开「设置 → 应用」，确认页面写着「只有选中的应用使用 VPN」。

## 首次设置

### 1. 在 Mac 上启动 Tailcat 网关

安装并打开 [Orca 桌面端](https://orca.dev/)。在 Mac 的「终端」中用 [Homebrew](https://brew.sh/zh-cn/) 安装 Tailcat。如果已安装 Tailcat，只需检查版本。

```bash
brew install tailcat
tailcat version
```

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

### 3. 在 Mac 上选择 Orca 地址

1. 打开「系统设置 → 网络」，选择当前连接的 Wi-Fi 或以太网，在「详细信息 → TCP/IP」中查看 IPv4 地址。
2. 打开 Orca 的「设置 → 移动端」（Settings → Mobile），选择「局域网」（LAN 或 Local only）。即使手机使用蜂窝网络，也选这一项。OpenTailcat 会把请求送到 Mac，由 Mac 上的 Tailcat 访问 Orca。
3. 在「此电脑的地址」中选择刚才查到的 IPv4 地址。

例如，Mac 的 IPv4 地址是 `192.168.1.23`，Orca 监听端口是 `6768`，那么手机的目标就是 `192.168.1.23:6768`。请用自己的地址和实际端口。不要填 `127.0.0.1`，它在手机上指向手机自身。

### 4. 在手机上配对 Orca

在 Mac 的「移动端」页面点「生成二维码」。打开 **Orca Mobile → 配对电脑（Pair）**，扫码或选择「粘贴配对码」。进入这台 Mac，打开一个正在使用的工作区。

两份凭据各有用途。**`tc…` 令牌交给 OpenTailcat，Orca 配对码交给 Orca Mobile**。配对会授予手机访问文件、终端和会话的权限。不要把任一凭据放进共享文档、截图或代码仓库。[Orca 手机配对说明](https://orca.dev/docs/mobile#pairing)

## Mac 登录后自动启动

**重启后，必须先登录创建网关的 macOS 账号。** 停在登录界面时，下面的登录项和后台任务都不会启动。登录后，Orca 和 Tailcat 会分别自动启动。

### 1. 将 Orca 加入登录项

在「系统设置 → 通用 → 登录项与扩展」的「登录时打开」中添加 Orca。[Apple 登录项说明](https://support.apple.com/guide/mac-help/open-items-automatically-when-you-log-in-mh15189/mac)

### 2. 让 Tailcat 在后台运行

先确认手机可以手动连接。在 Mac 上按 Ctrl+C 停止前台运行的 Tailcat。此时手机会短暂断开。若已有后台任务，请勿重复创建。

在终端运行 `command -v tailcat`，确认输出为可执行文件的绝对路径。下面的命令自动读取路径，创建当前用户的 [LaunchAgent](https://developer.apple.com/library/archive/documentation/MacOSX/Conceptual/BPSystemStartup/Chapters/CreatingLaunchdJobs.html)。如果网关密钥名不是 `orca`，将 `--key=orca` 改成实际名称。不要填入 `tc…` 令牌。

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

看到 `state = running` 表示 Tailcat 进程正在运行。若同名 plist 已存在，命令会保留原配置，请检查其中的程序路径和密钥名。

### 3. 验证自启动

保存工作，重启 Mac 并登录原账号。不要手动启动 Orca 或 Tailcat。确认 Orca 自动打开，随后在终端检查后台任务。

```bash
launchctl print "gui/$(id -u)/local.orca.tailcat" | grep 'state ='
```

看到 `state = running` 后，按下一节验证手机连接。

### 取消自启动

在「登录项与扩展」中移除 Orca。运行 `launchctl bootout "gui/$(id -u)/local.orca.tailcat"` 停止后台任务，再将 `~/Library/LaunchAgents/local.orca.tailcat.plist` 移出该目录。

## 离开 Mac 前，做一次跨网测试

1. 关闭手机 Wi-Fi，确认手机正在使用移动数据。重新连接 OpenTailcat。
2. 从 Orca Mobile 打开 Mac 上的一个空闲终端。在 Mac 的同一终端输入 `echo orca-check-123`，将数字换成临时选的值。
3. 确认手机能看到新输出。在没有其他任务依赖该 VPN 时，断开 OpenTailcat，再次改变数字并执行命令。
4. 观察手机能否继续实时更新。若断开后停止更新，重连后又能看到最新输出，就验证了这条路径。若断开后仍实时更新，检查 Orca 是否启用了 Relay 或另有可达路径。

## 日常使用与排查

| 现象 | 处理方法 |
|---|---|
| Mac 重启后网关无响应 | 检查是否已经登录原账号、LaunchAgent 是否运行、可执行文件路径是否变化。未配置自启动时，打开 Orca 并手动运行 `tailcat serve --key=orca exit-node` |
| VPN 已连接，Orca 仍离线 | 先核对应用列表的勾选含义并重连 VPN。再核对 Mac 的 IP 和 Orca 端口，确认 Orca 在所选地址上监听，且防火墙允许该连接 |
| Mac 换网后连不上 | 重新查 Mac 的 IPv4，在 Orca Mobile 主机卡片「⋯ → 编辑主机 → 地址」更新 `IP:端口`。仅地址变化时可以保留配对 |
| 二维码无效或过期 | 从 Mac 「设置 → 移动端」重新生成手机配对码。确认扫描的是手机配对码，避开应用下载码和桌面客户端访问链接 |
| 其他应用也走了Mac 的网络或无法联网 | 核对允许列表、排除列表及 Android 的「阻止未使用 VPN 的连接」设置。更改分流后重连 |

**换手机时**，在新手机导入可信保存的网关令牌，再单独配对 Orca。旧手机不再使用时，从 Mac 的「移动端」设置撤销其授权。

**手机丢失或令牌泄露时**，分别处理两层权限。在 Mac 上[撤销 Orca 手机授权](https://orca.dev/docs/mobile#revoke-a-phone-or-respond-to-a-lost-device)。若网关令牌也有泄露风险，停止旧出口节点，用新名称创建新密钥并启动网关，只向可信设备分发新令牌。使用旧密钥重启会让旧令牌继续有效。
