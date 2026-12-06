# zlive / 快门快传

尼康 Z 系列（重点 Z f）的安卓传输与遥控工具。目标是把 SnapBridge 的「连接老断、传得慢、批量难用」换成一个自己可控的客户端。

> 个人项目。使用公开的 PTP/IP（ISO 15740）、Android MTP 和 BLE GATT 协议，不包含尼康官方代码。

> 源码公开，当前处于测试阶段：暂不构建/发布 APK、Release 或 Tag。测试通过后发布第一版 `1.0.0`。

- 仓库：<https://github.com/YuchebHu/zlive>
- Issues：<https://github.com/YuchebHu/zlive/issues>

---

## 当前内部测试版：1.0.0-test.1

| 模块 | 状态 |
|---|---|
| Wi-Fi AP 模式（相机热点） | ✅ Z f 已验证 |
| Wi-Fi STA 模式（相机加入手机热点/路由器） | ✅ 已实现，待真机验证 |
| USB MTP（浏览/原图下载） | ✅ 已实现，待测速 |
| 相册：缩略图、预览、JPG/RAW/视频/未下载筛选 | ✅ |
| 双卡槽筛选 + 自动接收指定卡槽 | ✅ |
| 下载：分块、断点续传、进度/速度/ETA、全部停止 | ✅ |
| 传输历史/去重（默认跳过已下载） | ✅ |
| RAW 缩略图（NEF 内嵌 JPEG 兜底） | ✅ |
| NEF 保存到 `Download/ShutterRelay` | ✅ |
| 拍完自动接收（JPG/RAW/视频分开控制） | ✅ 待真机验证 |
| 遥控：实时取景、点屏对焦、AF、快门、自拍 | ✅ 部分待验证 |
| 遥控：照片/视频模式、录像开始/停止 | 🟡 协议已接，待 Z f 验证 |
| 遥控参数：光圈/EV/WB 写入 | ✅；模式/ISO 受机身拨盘限制 |
| 诊断日志：分享/复制 | ✅ |

### 已知限制

- 国行/亚洲版 Z f 的 Wi-Fi 只有 2.4GHz 802.11b/g/n，实际 3–6 MB/s；5GHz 是机型/地区限制，不是 App 能改的。
- 快门速度 `0x500D` 在多数 Z 机身远程只读，请用机身拨盘。
- 模式/ISO 写入可能被机身拨盘位置拒绝；把 ISO 拨盘转到 **C**、模式/快门拨盘转到可命令控制的位置。
- 点屏对焦需要：镜头 AF 开关在 **AF**，相机 AF 模式 **AF-S/AF-C**，AF 区域为 **单点/宽区域**；参数面板里有「尝试切单点 AF」。
- NP3 色彩配方、Photo Studio、蓝牙 GPS、PC 模式 4 位认证码配对尚未实现。

---

## 构建

要求：JDK 17+、Android SDK Platform 35、Build-Tools 35.0.0。

```bash
export ANDROID_HOME=$HOME/Android/Sdk
./gradlew :app:assembleDebug
```

产物：

```
app/build/outputs/apk/debug/app-debug.apk
```

安装：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

---

## 连接方式

### A. 相机热点（AP，稳定）

1. 相机：网络菜单 → 连接到智能设备 → Wi-Fi 连接 → 建立 Wi-Fi 连接
2. 手机连相机热点；提示无互联网时选“保持连接”
3. App → 连接页 → 相机地址 `192.168.1.1` → “连接相机 Wi-Fi”

### B. 手机热点（STA，可 5GHz）

1. 相机固件 ≥ 3.00；相机：网络菜单 → 连接到智能设备 → **Wi-Fi 连接（STA 模式）** → 创建配置文件 → 选手机热点
2. 手机热点建议开 **5GHz**（国行 Z f 只支持 2.4GHz，5GHz 不生效）
3. 手机热点保持开启，App → “手机热点 STA”
4. 找不到时，在相机网络信息里看 IP，填到地址栏再点 STA

### 小米 HyperOS 必做

- 设置 → WLAN → WLAN 助理 → 关闭“智能选网 / 自动切换移动数据”
- 应用管理 → 快门快传 → 省电策略 → 无限制
- USB 需要打开 OTG；HyperOS 约 10 分钟无操作会自动关闭 OTG

---

## 目录

```
app/src/main/java/com/yucheb/shutterrelay/
├── core/ptp/       PTP/IP 帧、握手、事务、Nikon 厂商指令
├── core/mtp/       Android MtpDevice 封装
├── core/net/       Wi-Fi 网络绑定、AP/STA 发现
├── core/transfer/  下载队列、MediaStore 保存
├── core/data/      设置、下载历史
├── core/model/     数据模型
├── core/CameraRepository.kt
├── service/        前台传输服务
└── ui/             Compose Material3 界面
```

关键设计：

- PTP/IP 双 TCP 连接（命令/数据 + 事件），严格按 ISO 15740
- 流式 `GetPartialObject` 下载，`.part` 断点续传
- socket/进程绑定相机网络，避免 Android 切回蜂窝
- 固定 Nikon GUID + TCP 连接后 350ms 再发初始化包
- USB 用 Android 官方 MTP，失败回退整文件 `importFile`
- 事件轮询 `0x90C7`，`0x4002/0xC101` 新照片自动入队

---

## 合规

- 不包含尼康官方（SnapBridge/NX MobileAir 等）代码或二进制。
- 不包含任何第三方付费应用的代码、模板、字体或素材。
- “Nikon”“Z f”等商标仅用于兼容性描述，本项目与尼康无隶属关系。

## License

[MIT](LICENSE) © 2026 Yucheb Hu
