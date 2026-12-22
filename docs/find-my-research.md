# Find My / 充电盒发声研究记录

> 研究范围：只记录现有仓库能力、公开资料和可复现的下一步实验。本文没有新增协议实现，也不把未经实体耳机验证的包标成可用功能。

## 结论先行

LibrePods 当前已经具备 **AirPods 的 AACP 控制链路、BLE 广播识别/解密，以及可选 ATT 通道**，但这些能力不等于已经接入 Apple Find My。当前最接近的基础是：从 AACP `0x30` 请求 AirPods 返回 `IRK` 和 `ENC_KEY`，再用它们识别旋转地址并解密 Apple 厂商广播中的电量、盒盖和佩戴状态。Find My 仍缺少归属密钥、Apple 账户侧注册/授权、离线广告轮换和报告服务链路。

“播放充电盒声音”也不能直接由一个猜测按钮安全地完成。仓库资料里已有的是 **充电提示音配置**，包括 AACP control command `0x31` 的 `In Case Tone config`，以及 `docs/AAP Definitions.md` 记录的充电提示音开关包。它们描述的是设置项，不是已验证的“立即让盒子响铃”命令。Apple 公开文档把 Find My 中的 `Play Sound` 作为独立能力，并明确支持部分型号的充电盒单独发声。

## 1. 当前已经具备什么

### AACP 与 ATT 传输

- `docs/AAP Definitions.md` 记录 AAP 建立在 L2CAP 上，主控制通道 PSM 为 `0x1001`（4097）。
- `android-legacy/app/src/main/java/me/kavishdevar/librepods/services/AirPodsService.kt` 通过 `createBluetoothSocket(..., psm = 0x1001)` 建立 AACP，并先发送握手、特性/通知请求和 `0x30` proximity keys 请求。
- 同一文件会按机型能力可选地打开 **ATT PSM 31**，启动 `ATTManagerv2`，读取 `ATTHandles` 中已知的透明度和听力相关 characteristic。ATT 目前是已知设置的读写通道，不是 Find My 通道。
- `android-legacy/app/src/main/java/me/kavishdevar/librepods/bluetooth/ATTManager.kt` 对 ATT 请求、响应、通知、reader 归属和超时做了会话隔离。现有实现没有声明任何 Find My characteristic，也没有 case speaker 的已验证 ATT handle。

### AirPods proximity 广播

- `AACPManager.Opcodes.PROXIMITY_KEYS_REQ` 为 `0x30`，返回包中的 `0x31` 被解析为 `IRK` 和 `ENC_KEY` 两类 16 字节值。`AirPodsService` 会请求两类 key，并按设备归属写入设置。
- `BLEManager` 过滤 Apple manufacturer ID `0x004C` 的 AirPods 广播，使用 `BluetoothCryptography` 的 AES-128 Bluetooth `ah`/RPA 校验和保存的 `IRK` 验证旋转地址，再用 `ENC_KEY` 解密末段并解析电量、充电、入耳、盒盖和连接状态。
- 这套 key 的用途是 **识别和读取近场 AirPods 广播**。它们没有被仓库证明是 Find My 的 master beacon/offline-finding seed，也没有提供 Apple Find My 报告解密能力。

### 充电盒提示音相关资料

- `docs/control_commands.md` 把 AACP control command `0x31` 标成 `In Case Tone config`，并给出 `0x01`/`0x02` 的启用/禁用含义。`AACPManager` 目前只有枚举和通用控制包构造能力，仓库中没有针对 `0x31` 的已验收播放调用。
- `docs/AAP Definitions.md` 另记录了 `12 3A 00 01 00 08 [setting]` 这一充电时提示音开关包，测试对象是带盒内扬声器的 AirPods Pro 2。该记录仍属于协议笔记，不能推出它能在合盖、离线或 Find My 场景下立即播放声音。
- `README.md` 和 `docs/airpods-5-parity-2026-10-06.md` 都把 Find My、盒子发声和相关能力列为未实现或需要进一步逆向，现状描述与源码一致。

## 2. 缺失的协议、密钥和设备验证

### Case speaker `Play Sound`

至少还缺以下证据，才能把它实现成真实功能：

1. **目标与路由**。需要确定 iPhone 在 Find My 中选择“耳机、左耳、右耳、还是充电盒”时，实际把命令送到哪个组件。盒子可能通过自己的无线电路径、在盒盖打开时经耳机转发，或由另一条未记录的控制通道接收。
2. **命令格式和状态机**。需要从 Apple 主机抓到开始、持续、停止、超时、低电量、盒盖开合和断连时的完整交互，并确认是否有 nonce、计数器、确认包或一次性授权。`0x31` 配置包不能替代这些证据。
3. **认证材料**。需要知道播放命令是否使用设备配对上下文、Find My 归属密钥、case 自己的密钥或会话派生值。现有 `IRK`/`ENC_KEY` 只证明能做附近广播识别，不能当作播放授权。
4. **机型和固件矩阵**。Apple 公开文档只对部分型号承诺可以单独播放充电盒声音。至少需要对带扬声器的 AirPods Pro 2、AirPods 4 ANC 或同等型号逐一记录固件、盒盖状态和实际听感。
5. **确认语义**。必须区分“写入成功”“收到协议响应”和“盒内扬声器确实响了”。没有实体设备的可听验收，不能把按钮标成成功。

### Find My network

Find My 的缺口更大：

1. **Apple 账户侧注册与设备归属**。Apple 的公开说明要求先在已登录 Apple Account 的 iPhone/iPad 上配对，并在设备丢失前打开 Find My network。Apple Developer 页面说明 Find My Network Accessory 的技术规格和资源通过 MFi 计划提供，公开页面没有给出 AirPods 的完整私有协议。
2. **离线查找广告密钥**。公开的 OpenHaystack 研究描述了以椭圆曲线公私钥生成轮换广告，并由附近 iPhone 用广告公钥加密位置报告后上传。对于 AirPods，仓库当前只拿到并使用 `IRK`/`ENC_KEY`。项目中的进一步研究指出，AirPods 的 offline-finding seed/master beacon secret 是另一个待提取材料，这一点应视为研究线索，不能当作已确认的仓库事实。
3. **广告轮换与报告链路**。需要复现 AirPods 的 Find My BLE advertising 格式、时间轮换、key ratchet、报告索引、服务端认证和位置报告解密。LibrePods 目前只解析近场 AirPods 状态广播，没有 Apple Find My 上传、查询或报告解密客户端。
4. **Find My UI/服务接入**。即使本地能生成或解析广告，也不代表 Android 能把设备注册进 Apple 的 Find My app。Apple 的公开资料把这部分放在 MFi/Apple 服务边界内，不能凭一个本地按钮伪造出合法的账户归属。
5. **反跟踪和隐私验证**。真正的实现需要证明丢失模式、未知跟踪器提醒、所有者变更、密钥轮换和报告不可被旁观者解密等行为没有被破坏。只复制一个静态公钥广告会形成可长期跟踪的设备，不能作为产品实现。

## 3. 为什么不能安全地伪造一个按钮

“按钮存在”只能证明 UI 发送了一个字节序列，不能证明它完成了查找功能。盲目把 `0x31`、`0x40` 或 `docs/AAP Definitions.md` 中的开关包接到按钮上，会有三个直接风险：

- **语义风险**：它可能只改写盒子的充电提示音偏好，完全不会启动 Find My 的即时播放。
- **设备风险**：错误的长度、值、目标组件或时机可能改变持久设置、打断当前连接，或者在不支持的固件上产生不可预测状态。
- **安全风险**：如果播放命令受 Find My 所有者密钥或一次性会话保护，伪造调用要么无效，要么绕过了本应存在的所有者确认和反跟踪保护。把一个无效调用包装成“查找”会给用户错误的位置/声音反馈。

因此当前合理边界是：**可以保留研究入口和抓包工具位，但不能发布一个宣称能让盒子响铃或加入 Find My 的按钮，直到命令、密钥、归属和实体结果全部被验证。**

## 4. 最小可行抓包实验

目标是先回答“播放命令走哪条链路、使用什么授权材料”，不修改设备固件，也不向未知 characteristic 盲写。

### 实验条件

- 一套带盒内扬声器的 AirPods，优先 AirPods Pro 2 或 AirPods 4 ANC，记录准确的型号、盒子型号和固件版本。
- 一部已登录设备所有者 Apple Account 的 iPhone，打开 Find My network。开始前先用 Apple 的 Find My 页面确认能分别看到耳机和充电盒，并能在近处触发 `Play Sound`。
- 同一套设备保持可恢复的配对状态。每轮只改变一个变量，保留时间戳、盒盖状态、电量、是否连接 iPhone、选择的目标组件和实际听感。

### 抓包顺序

1. **基线**：只连接 AirPods，记录 AACP PSM `0x1001` 的握手、通知、`0x30` proximity keys 交换，以及现有 BLE 状态广告。确认这些包与 LibrePods 的 `IRK`/`ENC_KEY` 识别路径一致。
2. **充电提示音开关**：在 iPhone 中只切换 case charging sound，分别抓取 AACP、ATT PSM 31 和 BLE。验证它是否真的走 `0x31` 或 `12 3A ... 08`，并把这个结果与“播放声音”实验分开。
3. **近场播放**：盒盖关闭、盒盖打开、耳机在盒内、耳机取出四种状态下，从 Find My 选择 case 播放和停止。分别记录开始包、重复包、停止包、响应包和连接变化，直到声音实际结束。
4. **离线播放**：让 AirPods 离开 iPhone 的直接连接范围，确认 Find My network 已开启，再请求播放。把 iPhone 与 AirPods 之间的 BLE 广播、可能的后台网络请求和回到近场后的延迟分开分析。
5. **广告轮换**：在不触发播放的情况下连续保存 AirPods 的 Apple manufacturer data，观察地址、payload、周期和密文变化。不要把 `IRK`/`ENC_KEY` 或 Apple 账户 token 提交到仓库。

### 通过标准

只有同时满足以下条件，才允许进入实现评估：

- 已能按时间顺序解释目标组件、传输通道、请求/响应和停止语义。
- 已确认所需密钥的来源、生命周期、所有者绑定和失败处理，且没有把附近广播 key 当成 Find My seed。
- 在至少一个具体机型/固件上，复现包后盒子真实发声，并能停止或自然结束。日志中的“写入成功”不算通过。
- Find My 侧能解释广告轮换、报告加密和 Apple 账户归属。若只能做到本地解析或自建地图，应明确称为实验性客户端能力，不宣称已接入 Apple Find My app。

## 5. 实现边界与下一步

### 可以做的最小工作

- 增加只读抓包/解析记录，复用现有 AACP 和 ATT 会话归属机制，先保存脱敏后的包长度、方向、状态和字段，不保存账户凭据或原始私钥。
- 为 `IRK`、`ENC_KEY`、候选 offline-finding seed 建立不同的类型和来源标记。未证明来源前不能合并、覆盖或自动尝试。
- 在实验完成后，按型号和固件增加能力矩阵。只有出现真实设备确认和明确响应语义的型号才可暴露后续入口。
- 如果抓包证明 case play-sound 是本地、所有者已认证的 AACP/ATT 命令，可以先实现设备型号门控的实验性调用，并把“发送成功”和“发声确认”分成两个状态。

### 当前不应做的工作

- 不把 `IRK` 或 `ENC_KEY` 直接当成 Find My master beacon secret。
- 不凭 `0x31` 或 `12 3A ...` 包新增“查找盒子”按钮。
- 不伪造静态 Find My 广告，不把第三方 Apple 账户 token、私钥或抓包原文写进仓库。
- 不承诺 Android 能把 AirPods 注册到 Apple Find My app。Apple 的 MFi/服务端授权边界需要单独满足。

## 参考资料

### 仓库内资料

- [`README.md` 的 Find My 状态](../README.md#find-my)
- [`docs/AAP Definitions.md`](AAP%20Definitions.md)，包括 AACP PSM、proximity keys 和 case charging sound 记录
- [`docs/control_commands.md`](control_commands.md)，包括 `0x31 In Case Tone config` 和 `0x40 In Case Tone Volume`
- [`android-legacy/app/src/main/java/me/kavishdevar/librepods/services/AirPodsService.kt`](../android-legacy/app/src/main/java/me/kavishdevar/librepods/services/AirPodsService.kt)
- [`android-legacy/app/src/main/java/me/kavishdevar/librepods/bluetooth/AACPManager.kt`](../android-legacy/app/src/main/java/me/kavishdevar/librepods/bluetooth/AACPManager.kt)
- [`android-legacy/app/src/main/java/me/kavishdevar/librepods/bluetooth/ATTManager.kt`](../android-legacy/app/src/main/java/me/kavishdevar/librepods/bluetooth/ATTManager.kt)
- [`android-legacy/app/src/main/java/me/kavishdevar/librepods/bluetooth/BLEManager.kt`](../android-legacy/app/src/main/java/me/kavishdevar/librepods/bluetooth/BLEManager.kt)
- [`android-legacy/app/src/main/java/me/kavishdevar/librepods/utils/BluetoothCryptography.kt`](../android-legacy/app/src/main/java/me/kavishdevar/librepods/utils/BluetoothCryptography.kt)

### 公开资料

- [Apple Developer：Find My network](https://developer.apple.com/find-my/)，说明 Find My Network Accessory 的技术规格通过 MFi 计划提供。
- [Apple Support：Find your AirPods](https://support.apple.com/guide/airpods/find-your-airpods-dev8e8b93d71/web)，说明 AirPods 需要在已登录 Apple Account 的设备上启用 Find My network，并列出支持充电盒单独播放声音的型号和条件。
- [小米耳夹式耳机官方产品页](https://www.mi.com/prod/xiaomi-clip)，明确写出小米耳机的远程查找、近距离响铃查找，以及分别控制耳机本体和耳机盒播放铃声的产品能力。
- [Xiaomi 18 官方产品页](https://www.mi.com/prod/xiaomi-18)，只把 AirPods 适配描述为电量、降噪和耳机查找等控制功能，没有公开 AirPods 世代、盒子响铃或小米查找网络的协议细节。
- [OpenHaystack README](https://github.com/seemoo-lab/openhaystack/blob/main/README.md)，公开说明离线查找广告、公钥部署和附近 iPhone 加密上传位置报告的高层模型。它是公开研究项目，不能替代 Apple 的 AirPods/MFi 私有规格。
- [LibrePods issue #102](https://github.com/librepods-org/librepods/issues/102)，记录充电盒 GATT 服务位于盒子自身无线电路径，现有项目仍缺少盒子认证和可用写入语义。
- [podsd 的 AirPods 能力表](https://github.com/madeitdisfar/podsd)，将 `0x31` 记录为未验证、从未由项目发送的 In-Case Tone 配置，并把充电盒声音和 Find My 分别列为未完成能力。
- [LibrePods issue #713](https://github.com/librepods-org/librepods/issues/713)，项目内关于 Find My 缺失项的研究线索，特别是 offline-finding seed 与现有 proximity keys 的区别。该 issue 是研究线索，不是 Apple 官方规范。
- [LibrePods issue #599](https://github.com/librepods-org/librepods/issues/599)，记录 case Find My 反跟踪提示音与 LibrePods 尚未支持 Find My 的背景。

## 小米方向的公开资料核实

小米的公开页面已经能确认两件事，但它们属于不同产品能力，不能直接拼成 AirPods 的远程查找实现。

### 小米自有耳机的远程查找与盒子响铃

小米耳夹式耳机的官方产品页明确写有“远程查找”和“近距离响铃查找”，并说明手机端可以分别控制耳机本体和耳机盒播放铃声。该页面还给出了小米澎湃 OS 3、查找设备 App 版本和支持机型范围。这是小米自有耳机接入小米查找网络的产品证据。

它不能证明 AirPods 使用了同一条协议。小米耳机可以由小米固件、小米账号和小米查找服务共同完成注册、广播、位置上报和响铃控制，AirPods 没有公开的等价注册接口。

### 小米对 AirPods 的公开承诺

Xiaomi 18 的官方页面写的是“AirPods 深度适配”，功能描述包括连接后查看电量、降噪切换和“耳机查找等控制功能”。页面没有列出 AirPods 世代、没有说明是否支持充电盒单独响铃，也没有把这项能力描述成小米查找网络的远程定位。因此这条资料只能证明小米在部分新机系统中做了 AirPods 适配入口，不能证明老款 AirPods 已获得关盖后远程响铃。

同一页面也没有公开 AirPods 的传输、认证或密钥流程。要判断它是否真的能在关盖后让盒子发声，仍然需要指定 Xiaomi 手机、HyperOS 版本、AirPods 型号和固件的实机复现，记录查找页面选择的目标、盒盖状态、蓝牙连接状态、请求方向和实体发声结果。

### 对 LibrePods 的决定

当前最稳妥的实现顺序是：

1. 先实现本地“附近可见性”记录和能力矩阵，显示最后一次收到 AirPods 广播的时间、地址轮换是否能解密、盒盖状态和电量来源。
2. 取得一套带盒内扬声器的 AirPods 和一部支持该入口的 Xiaomi 手机后，分别抓取充电提示音设置与 Find/响铃动作。两者必须分开实验。
3. 只有在确认盒子 GATT 的认证、写入特征、播放请求、停止语义和实体听感后，才添加型号门控的实验性“附近响铃”入口。
4. 远程位置和离线查找仍需要 Apple Find My 或小米网络的账户注册与服务端协议。LibrePods 当前没有合法的账户归属接口，不能把本地广播扫描称作网络查找。

### 按能力拆分后的判断

| 目标能力 | 小米对 AirPods 的公开证据 | 对 LibrePods 的可落地定义 |
| --- | --- | --- |
| 最后一次连接位置 | 有公开系统适配和体验资料支持 | 可以记录本机最后一次成功连接的位置，但必须显示时间和来源 |
| 近距离耳机响铃 | 有公开资料描述为让耳机本体播放声音 | 可作为未来的近距离实验入口，前提是确认实际命令和实体听感 |
| 小米离线查找网络 | 小米官方对 Xiaomi Tag 和自有耳机有明确网络说明，没有把普通 AirPods 列入同一协议 | 不能把 AirPods 广播扫描或最后位置标为小米网络定位 |
| 关盖后充电盒响铃 | 老款盒子通常没有盒内扬声器，新款带扬声器的盒子也没有公开的 HyperOS 普适承诺 | 只有抓包、型号门控和实体发声都通过后才考虑实现 |

这一区分也解释了“可以查找 AirPods”和“像 Apple Find My 一样由周围设备持续上报”之间的差异。小米云服务对离线查找网络和 Xiaomi Tag 会明确描述周围设备协助发现与位置上报，而 AirPods 适配页面只描述系统控制入口。

对老款 AirPods，目标应进一步收窄为“最后连接位置加近距离耳机本体响铃”。AirPods 1、2、Pro 1、AirPods 3 和普通 AirPods 4 没有足够的公开证据支持关盖后充电盒响铃，其中 Pro 1 充电盒还没有扬声器。AirPods 4 ANC、AirPods Pro 2 和更新型号的部分充电盒具备扬声器，但这只证明硬件条件存在，不能替代 HyperOS 版本、具体固件和实际发声验证。

## 研究状态

截至 2026-12-20，本文交付的是协议边界、公开资料核实和实验设计。没有宣称已实现 case `Play Sound`、Apple Find My network、Find My app 注册、离线位置报告或 UWB 精确查找。
